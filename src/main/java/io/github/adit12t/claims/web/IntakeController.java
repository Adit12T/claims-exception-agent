package io.github.adit12t.claims.web;

import io.github.adit12t.claims.intake.IntakeService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** Partner file intake: an 837P-shaped X12 file in, a triage report out. */
@RestController
public class IntakeController {

    private final IntakeService intake;

    public IntakeController(IntakeService intake) {
        this.intake = intake;
    }

    @PostMapping(path = "/intake/x12", consumes = {MediaType.TEXT_PLAIN_VALUE, "application/edi-x12"})
    public IntakeService.Report ingest(@RequestBody String body, Principal user) {
        return intake.ingest(body, user.getName());
    }
}
