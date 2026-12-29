package io.github.adit12t.claims.web;

import io.github.adit12t.claims.intake.IntakeService;
import io.github.adit12t.claims.job.IntakeJob;
import io.github.adit12t.claims.job.IntakeJobs;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;

/** Partner file intake: an 837P-shaped X12 file in, a triage report out. */
@RestController
public class IntakeController {

    private final IntakeService intake;
    private final IntakeJobs jobs;

    public IntakeController(IntakeService intake, IntakeJobs jobs) {
        this.intake = intake;
        this.jobs = jobs;
    }

    @PostMapping(path = "/intake/x12", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/edi-x12"})
    public IntakeService.Report ingest(@RequestBody String body, Principal user) {
        return intake.ingest(body, user.getName());
    }

    /** The same work in the background. It continues after a restart. Send the same file again to get the same job. */
    @PostMapping(path = "/intake/x12/jobs", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/edi-x12"})
    public ResponseEntity<IntakeJob> submit(@RequestBody String body, Principal user) {
        IntakeJob job = jobs.submit(body, user.getName());
        return ResponseEntity.accepted().location(URI.create("/intake/jobs/" + job.jobId())).body(job);
    }

    @GetMapping("/intake/jobs/{jobId}")
    public ResponseEntity<IntakeJob> job(@PathVariable String jobId) {
        return ResponseEntity.of(jobs.find(jobId));
    }
}
