package io.github.adit12t.claims.job;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.intake.IntakeService;
import io.github.adit12t.claims.intake.IntakeService.Report;
import io.github.adit12t.claims.job.IntakeJobStore.Work;
import io.github.adit12t.claims.service.Ledger;

import java.time.Clock;
import java.util.Optional;

/**
 * The steps of an intake job. Each one can run again after a crash, at any point, without a second effect:
 * a claim that has a case keeps it, and a job that has ended stays as it is. That property, not the runner,
 * is what makes recovery correct. Both runners (local and Temporal) only call these methods.
 */
public class IntakeSteps {

    /** Claims per step. Small, so a crash repeats little work. */
    public static final int BATCH = 10;

    private final IntakeService intake;
    private final IntakeJobStore jobs;
    private final AuditLog audit;
    private final Ledger ledger;
    private final Clock clock;

    public IntakeSteps(IntakeService intake, IntakeJobStore jobs, AuditLog audit, Ledger ledger, Clock clock) {
        this.intake = intake;
        this.jobs = jobs;
        this.audit = audit;
        this.ledger = ledger;
        this.clock = clock;
    }

    /** Opens the cases of the next batch. Returns false when no claims are left. */
    public boolean nextBatch(String jobId, Runnable afterEach) {
        Optional<Work> found = jobs.work(jobId);
        if (found.isEmpty()) {
            return false;
        }
        Work w = found.get();
        int total = jobs.find(jobId).orElseThrow().claimsTotal();
        if (w.claimsDone() >= total) {
            return false;
        }
        int to = Math.min(w.claimsDone() + BATCH, total);
        intake.openCases(w.body(), w.submittedBy(), w.claimsDone(), to, afterEach);
        jobs.progress(jobId, to);
        return to < total;
    }

    /** Stores the report, removes the file text and writes the audit entry, all in one transaction. */
    public void finish(String jobId) {
        jobs.work(jobId).ifPresent(w -> {
            Report report = intake.report(w.body(), w.submittedBy());
            ledger.run(() -> {
                if (jobs.finish(jobId, report, clock.instant())) {
                    intake.recordIngested(report, w.submittedBy());
                }
            });
        });
    }

    public void fail(String jobId, String reason) {
        ledger.run(() -> {
            if (jobs.fail(jobId, reason, clock.instant())) {
                audit.append("INTAKE", "INTAKE_FAILED", "intake-job", jobId + ": " + reason);
            }
        });
    }
}
