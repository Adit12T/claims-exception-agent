package io.github.adit12t.claims.job;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/** Temporal workflow for one partner file. It carries only the job id, so no claim data reaches the Temporal server. */
@WorkflowInterface
public interface IntakeWorkflow {

    @WorkflowMethod
    void run(String jobId);
}
