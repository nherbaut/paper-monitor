package top.nextnet.paper.monitor.model;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import top.nextnet.paper.monitor.service.QuickSetupWorkflows;
import top.nextnet.paper.monitor.service.WorkflowStateConfig;

@Entity
public class LogicalFeed extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(nullable = false, unique = true, length = 120)
    public String name;

    @Column(length = 500)
    public String description;

    public Long scholarQueryId;

    @Column(length = 20000)
    public String scholarQuery;

    @Column(length = 20000)
    public String workflowStates;

    @Column(length = 20000)
    public String eligibilityExclusionTaxonomy;

    @Column(length = 20000)
    public String eligibilityInclusionTaxonomy;

    @Column(length = 255)
    public String gitRepoToken;

    @Column(length = 64)
    public String lastProcessedGitCommit;

    @Column(length = 255)
    public String githubRepoOwner;

    @Column(length = 255)
    public String githubRepoName;

    @Column(length = 255)
    public String githubRepoBranch;

    public Long githubInstallationId;

    public Long githubRepoId;

    @Column(length = 64)
    public String githubLastPushedCommit;

    public Instant githubLastPushedAt;

    @Column(nullable = false)
    public boolean publicReadable;

    @Column(nullable = false, columnDefinition = "boolean default true")
    public boolean notifyOnNewRssPapers = true;

    public Instant lastRssDigestSentAt = Instant.now();

    @Column(nullable = false, columnDefinition = "boolean default false")
    public boolean archived;

    @Column(length = 36, unique = true)
    public String publicShareToken;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    public AppUser owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    public AppUser githubSyncUser;

    @OneToMany(mappedBy = "logicalFeed", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    public List<Feed> feeds = new ArrayList<>();

    @OneToMany(mappedBy = "logicalFeed", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    public List<LogicalFeedAccessGrant> accessGrants = new ArrayList<>();

    @OneToMany(mappedBy = "logicalFeed", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    public List<MendeleyFeedSync> mendeleyFeedSyncs = new ArrayList<>();

    @OneToMany(mappedBy = "logicalFeed", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    public List<LogicalFeedInvitation> invitations = new ArrayList<>();

    @Transient
    public Map<String, Long> paperCountsByState = new LinkedHashMap<>();

    @Transient
    public String gitRepoUrl;

    @Transient
    public String publicUrl;

    @Transient
    public String scholarQueryUrl;

    @Transient
    public String diagramUrl;

    @Transient
    public String gitSyncError;

    @Transient
    public String githubRepoUrl;

    @Transient
    public String githubSyncError;

    @Transient
    public boolean viewerCanAdmin;

    @Transient
    public long totalPaperCount;

    @Transient
    public long recentNewPaperCount;

    public List<String> workflowStateList() {
        return workflowConfig().leafStates();
    }

    public List<String> pollingIntakeStates() {
        return workflowConfig().pollingIntakeStates();
    }

    public List<WorkflowStateConfig.State> pollingIntakeStateOptions() {
        var workflow = workflowConfig();
        var allowed = workflow.pollingIntakeStates();
        return workflow.states().stream().filter(state -> allowed.contains(state.id())).toList();
    }

    public List<String> topLevelWorkflowStateList() {
        return workflowConfig().topLevelStates();
    }

    public WorkflowStateConfig workflowConfig() {
        return WorkflowStateConfig.parse(workflowStates);
    }

    public String workflowStatesText() {
        return workflowConfig().toYaml();
    }

    public String workflowStatesToken() {
        return workflowConfig().topLevelToken();
    }

    public String workflowLeafStatesToken() {
        return String.join("|", workflowStateList());
    }

    public String workflowTreeJson() {
        return workflowConfig().treeJson();
    }

    public String workflowConfigJson() {
        return workflowConfig().configJson();
    }

    public String initialPaperStatus() {
        if (workflowStateList().isEmpty()) {
            throw new IllegalStateException("Logical feed has no workflow states configured");
        }
        return workflowConfig().initialPaperStatus();
    }

    public boolean usesDefaultMiageWorkflow() {
        return QuickSetupWorkflows.isDefaultMiageWorkflow(workflowConfig());
    }

    public String paperCountsToken() {
        return topLevelWorkflowStateList().stream()
                .map((state) -> state + ":" + paperCountsByState.getOrDefault(state, 0L))
                .collect(Collectors.joining("|"));
    }

    public String paperCountsSummary() {
        return topLevelWorkflowStateList().stream()
                .map((state) -> state + " " + paperCountsByState.getOrDefault(state, 0L))
                .collect(Collectors.joining(" · "));
    }

    public String readerLabel() {
        String summary = paperCountsSummary();
        if (summary.isBlank()) {
            return name;
        }
        return name + " (" + summary + ")";
    }

    public boolean isOwnedBy(AppUser user) {
        return user != null && owner != null && owner.id != null && owner.id.equals(user.id);
    }

    public boolean hasGithubRepo() {
        return githubRepoOwner != null && !githubRepoOwner.isBlank()
                && githubRepoName != null && !githubRepoName.isBlank();
    }

    public Long sourceScholarQueryId() {
        if (scholarQueryId != null) {
            return scholarQueryId;
        }
        // Older setup versions stored only this description, then deleted the draft.
        String prefix = "Created from MIAGE Scholar query ";
        if (description == null || !description.startsWith(prefix)) {
            return null;
        }
        try {
            return Long.valueOf(description.substring(prefix.length()).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
