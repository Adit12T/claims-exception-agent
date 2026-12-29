package io.github.adit12t.claims.job;

import io.github.adit12t.claims.intake.IntakeService.Report;

import java.time.Instant;

/** Progress of one partner file. The file text is not part of this view. */
public record IntakeJob(String jobId, State state, String submittedBy, int claimsTotal, int claimsDone, int attempts,
                        Report report, String error, Instant createdAt, Instant finishedAt) {

    public enum State { RUNNING, DONE, FAILED }
}
