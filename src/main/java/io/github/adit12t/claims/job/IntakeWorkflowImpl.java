package io.github.adit12t.claims.job;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.workflow.Workflow;

import java.time.Duration;

public class IntakeWorkflowImpl implements IntakeWorkflow {

    /** Without a heartbeat for this long, Temporal gives the step to another worker. */
    static final Duration HEARTBEAT = Duration.ofSeconds(60);

    private final IntakeActivities steps;

    IntakeWorkflowImpl(Duration heartbeat) {
        steps = Workflow.newActivityStub(IntakeActivities.class, ActivityOptions.newBuilder()
                .setStartToCloseTimeout(Duration.ofMinutes(15))
                .setHeartbeatTimeout(heartbeat)
                .setRetryOptions(RetryOptions.newBuilder().setInitialInterval(Duration.ofSeconds(1))
                        .setMaximumInterval(Duration.ofMinutes(1)).setMaximumAttempts(20).build())
                .build());
    }

    @Override
    public void run(String jobId) {
        try {
            boolean more = true;
            while (more) {
                more = steps.nextBatch(jobId);
            }
            steps.finish(jobId);
        } catch (ActivityFailure e) {
            steps.fail(jobId);
        }
    }
}
