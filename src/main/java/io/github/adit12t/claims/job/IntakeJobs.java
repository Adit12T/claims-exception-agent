package io.github.adit12t.claims.job;

import io.github.adit12t.claims.intake.IntakeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Optional;

/** Accepts partner files for background processing and makes sure that each one reaches an end. */
public class IntakeJobs {

    private static final Logger log = LoggerFactory.getLogger(IntakeJobs.class);

    private final IntakeService intake;
    private final IntakeJobStore jobs;
    private final IntakeRunner runner;
    private final Clock clock;

    public IntakeJobs(IntakeService intake, IntakeJobStore jobs, IntakeRunner runner, Clock clock) {
        this.intake = intake;
        this.jobs = jobs;
        this.runner = runner;
        this.clock = clock;
    }

    /** The id comes from the content, so a client that sends the same file again after a lost answer gets the same job. */
    public IntakeJob submit(String x12, String submittedBy) {
        if (x12.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("the file must not contain NUL characters");   // PostgreSQL cannot store them
        }
        String jobId = idOf(x12, submittedBy);
        if (jobs.find(jobId).isEmpty()) {
            try {
                jobs.insert(jobId, submittedBy, x12, intake.countClaims(x12), clock.instant());
            } catch (DuplicateKeyException e) {
                log.debug("the same file arrived twice at the same time");
            }
        }
        jobs.restart(jobId, x12);
        startSafely(jobId);
        return jobs.find(jobId).orElseThrow();
    }

    public Optional<IntakeJob> find(String jobId) {
        return jobs.find(jobId);
    }

    /** Starts every unfinished job that does not run yet. Called at start-up and at intervals. */
    public void resume() {
        jobs.running().forEach(this::startSafely);
    }

    private void startSafely(String jobId) {
        try {
            runner.start(jobId);
        } catch (RuntimeException e) {
            // The job is stored, so the next sweep starts it (for example when Temporal is reachable again).
            log.warn("an intake job could not start now: {}", e.getClass().getSimpleName());
        }
    }

    private static String idOf(String x12, String submittedBy) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(submittedBy.getBytes(StandardCharsets.UTF_8));
            sha.update((byte) 0);
            return "INTAKE-" + HexFormat.of().formatHex(sha.digest(x12.getBytes(StandardCharsets.UTF_8)), 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
