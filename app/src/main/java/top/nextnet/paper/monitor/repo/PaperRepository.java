package top.nextnet.paper.monitor.repo;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import top.nextnet.paper.monitor.model.LogicalFeed;
import top.nextnet.paper.monitor.model.Paper;

@ApplicationScoped
public class PaperRepository implements PanacheRepository<Paper> {

    public Optional<Paper> findByLogicalFeedAndSourceLink(LogicalFeed logicalFeed, String sourceLink) {
        return find("logicalFeed = ?1 and sourceLink = ?2", logicalFeed, sourceLink).firstResultOptional();
    }

    public Optional<Paper> findByShareToken(String shareToken) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.shareToken = ?1",
                shareToken)
                .firstResultOptional();
    }

    public List<Paper> findRecentForLogicalFeed(LogicalFeed logicalFeed, int limit) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed = ?1 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeed)
                .page(0, limit)
                .list();
    }

    public List<Paper> findRecent(int limit) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc")
                .page(0, limit)
                .list();
    }

    public List<Paper> findAllForReader() {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc")
                .list();
    }

    public List<Paper> findAllForReader(LogicalFeed logicalFeed) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed = ?1 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeed)
                .list();
    }

    public List<Paper> findAllForLogicalFeedIds(List<Long> logicalFeedIds) {
        if (logicalFeedIds == null || logicalFeedIds.isEmpty()) {
            return List.of();
        }
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed.id in ?1 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeedIds)
                .list();
    }

    public Optional<Paper> findForReader(Long id) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.id = ?1",
                id)
                .firstResultOptional();
    }

    public Optional<Paper> findForReaderForUpdate(Long id) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.id = ?1",
                id)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResultOptional();
    }

    public List<Paper> findByLogicalFeedAndStatus(LogicalFeed logicalFeed, String status) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed = ?1 and p.status = ?2 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeed, status)
                .list();
    }

    public List<Paper> findForTabExport(LogicalFeed logicalFeed, List<String> leafStates, String topLevelStatus) {
        List<String> matchingStates = leafStates.stream()
                .filter((state) -> state.equals(topLevelStatus) || state.startsWith(topLevelStatus + "/"))
                .toList();
        if (matchingStates.isEmpty()) {
            return List.of();
        }
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed = ?1 and p.status in ?2 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeed, matchingStates)
                .list();
    }

    public List<Paper> findAllForExport(LogicalFeed logicalFeed) {
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed "
                        + "where p.logicalFeed = ?1 "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeed)
                .list();
    }

    public List<Paper> findNewPapersForDigest(LogicalFeed logicalFeed, Instant after, Instant through) {
        return find("select p from Paper p "
                        + "join fetch p.feed f "
                        + "where p.logicalFeed = ?1 "
                        + "and p.discoveredAt > ?2 and p.discoveredAt <= ?3 "
                        + "order by f.name asc, p.publishedOn desc nulls last, p.discoveredAt asc",
                logicalFeed, after, through)
                .list();
    }

    public List<Paper> findRssImportsForClassification(List<Long> logicalFeedIds) {
        if (logicalFeedIds == null || logicalFeedIds.isEmpty()) {
            return List.of();
        }
        return find("select p from Paper p "
                        + "join fetch p.logicalFeed "
                        + "join fetch p.feed f "
                        + "where p.logicalFeed.id in ?1 "
                        + "and (f.url like 'http://%' or f.url like 'https://%') "
                        + "order by p.publishedOn desc nulls last, p.discoveredAt desc",
                logicalFeedIds)
                .list();
    }

    public Map<Long, Map<String, Long>> countByLogicalFeedAndStatus() {
        return countByLogicalFeedAndStatus(null);
    }

    public Map<Long, Map<String, Long>> countByLogicalFeedAndStatus(List<Long> logicalFeedIds) {
        if (logicalFeedIds != null && logicalFeedIds.isEmpty()) {
            return Map.of();
        }
        String where = logicalFeedIds == null ? "" : " where p.logicalFeed.id in :logicalFeedIds ";
        TypedQuery<Object[]> query = getEntityManager().createQuery(
                        "select p.logicalFeed.id, p.status, count(p) "
                                + "from Paper p "
                                + where
                                + "group by p.logicalFeed.id, p.status",
                        Object[].class);
        if (logicalFeedIds != null) {
            query.setParameter("logicalFeedIds", logicalFeedIds);
        }
        List<Object[]> rows = query.getResultList();

        Map<Long, Map<String, Long>> counts = new LinkedHashMap<>();
        for (Object[] row : rows) {
            Long logicalFeedId = (Long) row[0];
            String status = (String) row[1];
            Long count = (Long) row[2];
            counts.computeIfAbsent(logicalFeedId, (ignored) -> new LinkedHashMap<>())
                    .put(status, count);
        }
        return counts;
    }

    public Map<Long, Long> countRssIntakeByLogicalFeed(List<LogicalFeed> logicalFeeds) {
        if (logicalFeeds.isEmpty()) return Map.of();
        Map<Long, LogicalFeed> byId = logicalFeeds.stream().collect(
                java.util.stream.Collectors.toMap(feed -> feed.id, feed -> feed));
        List<Object[]> rows = getEntityManager().createQuery(
                        "select p.logicalFeed.id, p.status, f.intakeState, count(p) "
                                + "from Paper p join p.feed f "
                                + "where p.logicalFeed.id in :ids "
                                + "and (f.url like 'http://%' or f.url like 'https://%') "
                                + "group by p.logicalFeed.id, p.status, f.intakeState", Object[].class)
                .setParameter("ids", byId.keySet()).getResultList();
        Map<Long, Long> counts = new LinkedHashMap<>();
        for (Object[] row : rows) {
            LogicalFeed feed = byId.get((Long) row[0]);
            String intake = row[2] == null || ((String) row[2]).isBlank()
                    ? feed.initialPaperStatus() : (String) row[2];
            if (feed.pollingIntakeStates().contains(intake) && intake.equals(row[1])) {
                counts.merge(feed.id, (Long) row[3], Long::sum);
            }
        }
        return counts;
    }

    public long countDiscoveredSince(Instant threshold) {
        return count("discoveredAt >= ?1", threshold);
    }
}
