package io.github.adit12t.claims.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Default runner: this process does the work, and the database remembers how far it got. {@link IntakeJobs}
 * starts every unfinished job again at start-up and at intervals.
 */
public class LocalIntakeRunner implements IntakeRunner {

    /** Attempts in a row that finish no batch. */
    static final int MAX_ATTEMPTS = 5;

    private static final Logger log = LoggerFactory.getLogger(LocalIntakeRunner.class);

    private final IntakeSteps steps;
    private final IntakeJobStore jobs;
    private final Executor executor;
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public LocalIntakeRunner(IntakeSteps steps, IntakeJobStore jobs, Executor executor) {
        this.steps = steps;
        this.jobs = jobs;
        this.executor = executor;
    }

    @Override
    public void start(String jobId) {
        if (!active.add(jobId)) {
            return;
        }
        boolean accepted = false;
        try {
            executor.execute(() -> run(jobId));
            accepted = true;
        } finally {
            if (!accepted) {
                active.remove(jobId);
            }
        }
    }

    private void run(String jobId) {
        try {
            if (jobs.work(jobId).isEmpty()) {
                return;
            }
            if (jobs.countAttempt(jobId) > MAX_ATTEMPTS) {
                steps.fail(jobId, "stopped after " + MAX_ATTEMPTS + " attempts without progress");
                return;
            }
            boolean more = true;
            while (more) {
                more = steps.nextBatch(jobId, () -> { });
            }
            steps.finish(jobId);
        } catch (RuntimeException e) {
            // Type only: a message could hold claim data. The next sweep tries again.
            log.warn("an intake job stopped early and will be tried again: {}", e.getClass().getSimpleName());
        } finally {
            active.remove(jobId);
        }
    }
}
