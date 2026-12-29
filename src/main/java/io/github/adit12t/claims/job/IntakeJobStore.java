package io.github.adit12t.claims.job;

import io.github.adit12t.claims.intake.IntakeService.Report;
import io.github.adit12t.claims.job.IntakeJob.State;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Intake jobs in the database. */
public class IntakeJobStore {

    /** What a runner needs to work on a job. */
    public record Work(String body, String submittedBy, int claimsDone) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public IntakeJobStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void insert(String jobId, String submittedBy, String body, int claims, Instant now) {
        jdbc.sql("insert into intake_job (job_id, submitted_by, state, body, claims_total, claims_done, attempts, created_at) "
                        + "values (?, ?, ?, ?, ?, 0, 0, ?)")
                .params(jobId, submittedBy, State.RUNNING.name(), body, claims, now.toString()).update();
    }

    public Optional<IntakeJob> find(String jobId) {
        return jdbc.sql("select job_id, submitted_by, state, claims_total, claims_done, attempts, report, error, created_at, "
                + "finished_at from intake_job where job_id = ?").param(jobId).query(this::row).optional();
    }

    /** Empty when the job has ended, so a late or repeated call does nothing. */
    public Optional<Work> work(String jobId) {
        return jdbc.sql("select body, submitted_by, claims_done from intake_job where job_id = ? and state = ?")
                .params(jobId, State.RUNNING.name())
                .query((rs, n) -> new Work(rs.getString(1), rs.getString(2), rs.getInt(3))).optional();
    }

    public List<String> running() {
        return jdbc.sql("select job_id from intake_job where state = ? order by created_at, job_id")
                .param(State.RUNNING.name()).query(String.class).list();
    }

    /** Counts an attempt before the work starts, so a file that kills the process every time still runs out of attempts. */
    public int countAttempt(String jobId) {
        jdbc.sql("update intake_job set attempts = attempts + 1 where job_id = ?").param(jobId).update();
        return jdbc.sql("select attempts from intake_job where job_id = ?").param(jobId).query(Integer.class).single();
    }

    /** Progress sets the attempts back to zero: many restarts are fine as long as the job moves on. */
    public void progress(String jobId, int done) {
        jdbc.sql("update intake_job set claims_done = ?, attempts = 0 where job_id = ? and state = ? and claims_done < ?")
                .params(done, jobId, State.RUNNING.name(), done).update();
    }

    /** Returns false if the job had already ended. */
    public boolean finish(String jobId, Report report, Instant now) {
        return jdbc.sql("update intake_job set state = ?, report = ?, body = null, claims_done = claims_total, finished_at = ? "
                        + "where job_id = ? and state = ?")
                .params(State.DONE.name(), json.writeValueAsString(report), now.toString(), jobId, State.RUNNING.name())
                .update() == 1;
    }

    /** Returns false if the job had already ended. */
    public boolean fail(String jobId, String error, Instant now) {
        return jdbc.sql("update intake_job set state = ?, error = ?, body = null, finished_at = ? where job_id = ? and state = ?")
                .params(State.FAILED.name(), error, now.toString(), jobId, State.RUNNING.name()).update() == 1;
    }

    /** Lets a failed file run again when someone sends it again. */
    public void restart(String jobId, String body) {
        jdbc.sql("update intake_job set state = ?, body = ?, attempts = 0, error = null, finished_at = null where job_id = ? and state = ?")
                .params(State.RUNNING.name(), body, jobId, State.FAILED.name()).update();
    }

    private IntakeJob row(ResultSet rs, int n) throws SQLException {
        String report = rs.getString("report");
        String finished = rs.getString("finished_at");
        return new IntakeJob(rs.getString("job_id"), State.valueOf(rs.getString("state")), rs.getString("submitted_by"),
                rs.getInt("claims_total"), rs.getInt("claims_done"), rs.getInt("attempts"),
                report == null ? null : json.readValue(report, Report.class), rs.getString("error"),
                Instant.parse(rs.getString("created_at")), finished == null ? null : Instant.parse(finished));
    }
}
