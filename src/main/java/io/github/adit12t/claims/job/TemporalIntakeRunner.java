package io.github.adit12t.claims.job;

import io.temporal.activity.Activity;
import io.temporal.activity.ActivityExecutionContext;
import io.temporal.api.enums.v1.WorkflowIdReusePolicy;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;

/**
 * Optional runner ({@code CLAIMS_INTAKE_RUNNER=temporal}): Temporal schedules the steps, retries them, moves them to
 * another worker when one dies, and shows the history of each job.
 */
public class TemporalIntakeRunner implements IntakeRunner {

    public static final String TASK_QUEUE = "claims-intake";

    private static final Logger log = LoggerFactory.getLogger(TemporalIntakeRunner.class);

    private final WorkflowClient client;

    public TemporalIntakeRunner(WorkflowClient client) {
        this.client = client;
    }

    @Override
    public void start(String jobId) {
        IntakeWorkflow workflow = client.newWorkflowStub(IntakeWorkflow.class, WorkflowOptions.newBuilder()
                .setWorkflowId(jobId).setTaskQueue(TASK_QUEUE)
                .setWorkflowIdReusePolicy(WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_ALLOW_DUPLICATE).build());
        try {
            WorkflowClient.start(workflow::run, jobId);
        } catch (WorkflowExecutionAlreadyStarted e) {
            log.debug("the job already runs");
        }
    }

    public static void register(WorkerFactory factory, IntakeSteps steps) {
        register(factory, steps, IntakeWorkflowImpl.HEARTBEAT);
    }

    static void register(WorkerFactory factory, IntakeSteps steps, Duration heartbeat) {
        Worker worker = factory.newWorker(TASK_QUEUE);
        worker.registerWorkflowImplementationFactory(IntakeWorkflow.class, () -> new IntakeWorkflowImpl(heartbeat));
        worker.registerActivitiesImplementations(new Activities(steps));
    }

    private record Activities(IntakeSteps steps) implements IntakeActivities {

        @Override
        public boolean nextBatch(String jobId) {
            ActivityExecutionContext context = Activity.getExecutionContext();
            return steps.nextBatch(jobId, () -> context.heartbeat(null));
        }

        @Override
        public void finish(String jobId) {
            steps.finish(jobId);
        }

        @Override
        public void fail(String jobId) {
            steps.fail(jobId, "a step failed too many times");
        }
    }
}
