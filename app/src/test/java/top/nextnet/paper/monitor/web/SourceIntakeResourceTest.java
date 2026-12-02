package top.nextnet.paper.monitor.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import top.nextnet.paper.monitor.model.*;
import top.nextnet.paper.monitor.repo.PaperRepository;
import top.nextnet.paper.monitor.service.*;

@QuarkusTest
class SourceIntakeResourceTest {
    private static final String DATABASE = "IDENTIFICATION/DATABASE_IDENTIFIED";
    private static final String OTHER = "IDENTIFICATION/OTHER_IDENTIFIED";
    @Inject AuthService auth;
    @Inject LogicalFeedAccessService access;
    @Inject FeedPollingService poller;
    @Inject PaperBrowserService browser;
    @Inject PaperRepository papers;
    @Inject BackupService backups;
    private Long ownerId, readerId, logicalFeedId, sourceId;
    private String ownerToken, readerToken, rssUrl;
    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile String itemVersion;

    @BeforeEach
    void setUp() throws Exception {
        itemVersion = UUID.randomUUID().toString();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            String link = "https://example.org/" + itemVersion + exchange.getRequestURI().getPath();
            byte[] body = ("<rss version=\"2.0\"><channel><title>Gray literature</title><link>https://example.org</link>"
                    + "<description>Reports</description><item><title>A gray literature report</title><link>" + link
                    + "</link><description>Evidence from a report</description></item></channel></rss>")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/rss+xml");
            exchange.sendResponseHeaders(200, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        server.start();
        rssUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/reports.rss";
        QuarkusTransaction.requiringNew().run(() -> {
            AppUser owner = user("source-owner-");
            AppUser reader = user("source-reader-");
            ownerId = owner.id;
            readerId = reader.id;
            ownerToken = auth.createSession(owner).token;
            readerToken = auth.createSession(reader).token;
            LogicalFeed feed = new LogicalFeed();
            feed.name = "Gray literature review " + UUID.randomUUID();
            feed.owner = owner;
            feed.workflowStates = QuickSetupWorkflows.PRISMA;
            feed.persist();
            logicalFeedId = feed.id;
            access.grant(feed, reader, "READ");
            Feed source = new Feed();
            source.name = "Gray literature reports";
            source.url = rssUrl;
            source.logicalFeed = feed;
            source.pollIntervalMinutes = 1440;
            source.lastPolledAt = Instant.now();
            source.configureIntakeState(OTHER);
            source.persist();
            sourceId = source.id;
        });
    }

    private AppUser user(String prefix) {
        AppUser user = new AppUser();
        user.username = prefix + UUID.randomUUID();
        user.authProvider = "LOCAL";
        user.approved = true;
        user.emailVerified = true;
        user.persist();
        return user;
    }

    @AfterEach
    void cleanUp() {
        if (server != null) server.stop(0);
        QuarkusTransaction.requiringNew().run(() -> {
            PaperEvent.delete("paper.logicalFeed.id", logicalFeedId);
            LogicalFeedAccessGrant.delete("logicalFeed.id", logicalFeedId);
            LogicalFeed.deleteById(logicalFeedId);
            for (Long id : List.of(ownerId, readerId)) {
                UserSession.delete("user.id", id);
                AppUser.deleteById(id);
            }
        });
    }

    private io.restassured.response.Response update(String intakeState, String token) {
        return given().redirects().follow(false).cookie(auth.sessionCookieName(), token)
                .formParam("name", "Gray literature reports").formParam("url", rssUrl)
                .formParam("pollIntervalMinutes", 1440).formParam("logicalFeedId", logicalFeedId)
                .formParam("intakeState", intakeState).post("/feeds/" + sourceId + "/update");
    }

    @Test
    void pollsIntoSourceStateAndIncludesArrivalsInQueuesBadgesAndCounts() {
        poller.pollFeedById(sourceId);
        QuarkusTransaction.requiringNew().run(() -> {
            LogicalFeed feed = LogicalFeed.findById(logicalFeedId);
            Paper paper = Paper.find("logicalFeed.id", logicalFeedId).firstResult();
            assertEquals(OTHER, paper.status);
            assertTrue(HomeResource.isPaperInRssIntakeState(paper));
            var queue = new PaperBrowserService.Query(null, List.of(), null, true, List.of());
            assertEquals(1, browser.page(feed, queue, null, 30).items().size());
            assertEquals(1, browser.page(feed, queue, null, 30).total());
            var fresh = new PaperBrowserService.Query(null, List.of("new-papers"), null, false, List.of());
            assertEquals(1, browser.count(feed, fresh));
            assertEquals(1L, browser.facets(feed, new PaperBrowserService.Query(null, List.of(), null, false, List.of()))
                    .stream().filter(facet -> facet.key().equals("new-papers")).findFirst().orElseThrow().count());
            assertEquals(1L, papers.countRssIntakeByLogicalFeed(List.of(feed)).get(logicalFeedId));
        });
        var response = given().cookie(auth.sessionCookieName(), ownerToken).queryParam("classificationQueue", true)
                .queryParam("logicalFeedId", logicalFeedId).get("/api/papers/browser");
        assertEquals(200, response.statusCode());
        assertEquals(true, response.jsonPath().getBoolean("items[0].paperIsNew"));
    }

    @Test
    void differentSourcesKeepIndependentIntakeStatesWithinOnePaperFeed() {
        Long databaseSource = QuarkusTransaction.requiringNew().call(() -> {
            Feed source = new Feed();
            source.name = "Database papers";
            source.url = rssUrl.replace("reports.rss", "database.rss");
            source.logicalFeed = LogicalFeed.findById(logicalFeedId);
            source.pollIntervalMinutes = 1440;
            source.lastPolledAt = Instant.now();
            source.persist();
            return source.id;
        });
        poller.pollFeedById(sourceId);
        poller.pollFeedById(databaseSource);
        QuarkusTransaction.requiringNew().run(() -> {
            LogicalFeed feed = LogicalFeed.findById(logicalFeedId);
            var queue = new PaperBrowserService.Query(null, List.of(), null, true, List.of());
            assertEquals(2, browser.count(feed, queue));
            assertEquals(2L, papers.countRssIntakeByLogicalFeed(List.of(feed)).get(logicalFeedId));
            Paper report = Paper.find("feed.id", sourceId).firstResult();
            report.status = DATABASE;
            assertFalse(HomeResource.isPaperInRssIntakeState(report));
            assertEquals(1, browser.count(feed, queue));
            assertEquals(1, browser.count(feed,
                    new PaperBrowserService.Query(null, List.of("new-papers"), null, false, List.of())));
            assertEquals(1L, papers.countRssIntakeByLogicalFeed(List.of(feed)).get(logicalFeedId));
        });
    }

    @Test
    void defaultSourcesInheritAndChangingAnOverrideOnlyAffectsNewArrivals() {
        poller.pollFeedById(sourceId);
        update("", ownerToken).then().statusCode(303);
        itemVersion = UUID.randomUUID().toString();
        poller.pollFeedById(sourceId);
        QuarkusTransaction.requiringNew().run(() -> {
            Feed source = Feed.findById(sourceId);
            assertNull(source.intakeState);
            assertEquals(DATABASE, source.initialPaperStatus());
            assertEquals(1L, Paper.count("logicalFeed.id = ?1 and status = ?2", logicalFeedId, OTHER));
            assertEquals(1L, Paper.count("logicalFeed.id = ?1 and status = ?2", logicalFeedId, DATABASE));
            assertEquals(1L, papers.countRssIntakeByLogicalFeed(List.of(LogicalFeed.findById(logicalFeedId))).get(logicalFeedId));
        });
    }

    @Test
    void validatesSourceSettingsAndEnforcesFeedPermissions() {
        update("NOT_A_STATE", ownerToken).then().statusCode(400);
        update("ELIGIBILITY/DATABASE_EXCLUDED", ownerToken).then().statusCode(400);
        update(OTHER, readerToken).then().statusCode(403);
        QuarkusTransaction.requiringNew().run(() -> assertEquals(OTHER, ((Feed) Feed.findById(sourceId)).intakeState));
        given().redirects().follow(false).cookie(auth.sessionCookieName(), ownerToken)
                .formParam("name", "Another source").formParam("url", rssUrl + "?source=other")
                .formParam("logicalFeedId", logicalFeedId).formParam("intakeState", OTHER.toLowerCase())
                .post("/feeds").then().statusCode(303);
        QuarkusTransaction.requiringNew().run(() -> {
            Feed source = Feed.find("logicalFeed.id = ?1 and name = ?2", logicalFeedId, "Another source").firstResult();
            assertEquals(OTHER, source.intakeState);
        });
    }

    @Test
    void removedStatesFailBeforeFetchingAndCanBeReconfigured() {
        QuarkusTransaction.requiringNew().run(() -> {
            LogicalFeed feed = LogicalFeed.findById(logicalFeedId);
            feed.workflowStates = QuickSetupWorkflows.KANBAN;
        });
        poller.pollFeedById(sourceId);
        assertEquals(0, requests.get());
        QuarkusTransaction.requiringNew().run(() -> {
            Feed source = Feed.findById(sourceId);
            assertTrue(source.lastError.contains("no longer available"));
            assertEquals(0, source.lastPollCreatedPaperCount);
            assertEquals(0, Paper.count("logicalFeed.id", logicalFeedId));
        });
        String html = given().cookie(auth.sessionCookieName(), ownerToken).get("/admin")
                .then().statusCode(200).extract().asString();
        assertTrue(html.contains("Unavailable: " + OTHER));
        update("", ownerToken).then().statusCode(303);
        poller.pollFeedById(sourceId);
        QuarkusTransaction.requiringNew().run(() -> {
            assertNull(((Feed) Feed.findById(sourceId)).lastError);
            assertEquals("NEW", ((Paper) Paper.find("logicalFeed.id", logicalFeedId).firstResult()).status);
        });
    }

    @Test
    void backupsIncludeTheSourceOverride() {
        QuarkusTransaction.requiringNew().run(() -> {
            try {
                byte[] data = backups.exportZip(List.of(LogicalFeed.findById(logicalFeedId)), AppUser.findById(ownerId));
                try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
                    assertEquals("data.json", zip.getNextEntry().getName());
                    var root = (Map<?, ?>) JsonCodec.parse(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                    var feeds = (List<?>) root.get("feeds");
                    assertTrue(feeds.stream().anyMatch(feed -> OTHER.equals(((Map<?, ?>) feed).get("intakeState"))));
                }
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }

    @Test
    void browserChecks() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("paper-monitor.source-intake-browser-check"));
        ProcessBuilder builder = new ProcessBuilder("node", "src/test/browser/source-intake.cjs",
                logicalFeedId.toString(), sourceId.toString());
        builder.environment().put("PAPER_MONITOR_TEST_COOKIE", ownerToken);
        builder.inheritIO();
        assertEquals(0, builder.start().waitFor());
    }
}
