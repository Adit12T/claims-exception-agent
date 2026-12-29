package io.github.adit12t.claims.job;

import io.temporal.activity.ActivityInterface;

/** {@link IntakeSteps} as Temporal activities. */
@ActivityInterface
public interface IntakeActivities {

    boolean nextBatch(String jobId);

    void finish(String jobId);

    void fail(String jobId);
}
