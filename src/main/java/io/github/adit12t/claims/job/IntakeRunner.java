package io.github.adit12t.claims.job;

/** Runs intake jobs to the end, also after a crash. */
public interface IntakeRunner {

    /** Starts a job, or does nothing if it already runs here. Returns at once. */
    void start(String jobId);
}
