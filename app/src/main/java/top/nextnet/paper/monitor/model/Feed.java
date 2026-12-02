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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import top.nextnet.paper.monitor.service.WorkflowStateConfig;

@Entity
@Table(uniqueConstraints = {
        @UniqueConstraint(columnNames = {"logicalFeed_id", "name"}),
        @UniqueConstraint(columnNames = {"logicalFeed_id", "url"})
})
public class Feed extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(nullable = false, length = 120)
    public String name;

    @Column(nullable = false, length = 1000)
    public String url;

    @Column(nullable = false)
    public Integer pollIntervalMinutes = 60;

    /** Null inherits the paper feed's initial workflow state. */
    @Column(length = 64)
    public String intakeState;

    public Instant lastPolledAt;

    @Column(length = 1000)
    public String lastError;

    public Integer lastPollCreatedPaperCount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(nullable = false)
    public LogicalFeed logicalFeed;

    @OneToMany(mappedBy = "feed", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<Paper> papers = new ArrayList<>();

    public String initialPaperStatus() {
        var workflow = logicalFeed.workflowConfig();
        String state = intakeState == null || intakeState.isBlank()
                ? workflow.initialPaperStatus()
                : WorkflowStateConfig.normalizeStateId(intakeState);
        validateIntakeState(workflow, state);
        return state;
    }

    public void configureIntakeState(String value) {
        String state = WorkflowStateConfig.normalizeStateId(value);
        var workflow = logicalFeed.workflowConfig();
        validateIntakeState(workflow, state == null ? workflow.initialPaperStatus() : state);
        intakeState = state;
    }

    private void validateIntakeState(WorkflowStateConfig workflow, String state) {
        if (state == null || state.length() > 64 || !workflow.containsLeafState(state)) {
            throw new IllegalArgumentException("Source intake state is no longer available in the paper-feed workflow: "
                    + state + ". Choose another state in RSS source settings.");
        }
        if (!workflow.pollingIntakeStates().contains(state)) {
            throw new IllegalArgumentException("Source intake state requires classification reasons and cannot receive polled papers: " + state);
        }
    }

    public boolean intakeStateUnavailable() {
        return intakeState != null && !intakeState.isBlank()
                && !logicalFeed.pollingIntakeStates().contains(intakeState);
    }

    public int lastPollCreatedPaperCountValue() {
        return lastPollCreatedPaperCount == null || lastPollCreatedPaperCount < 0 ? 0 : lastPollCreatedPaperCount;
    }

    public boolean lastPollSucceeded() {
        return lastError == null || lastError.isBlank();
    }
}
