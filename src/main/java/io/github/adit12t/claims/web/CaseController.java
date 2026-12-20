package io.github.adit12t.claims.web;

import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.AuditEntry;
import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.CaseService.DecisionResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import io.github.adit12t.claims.resolve.Evidence;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
public class CaseController {

    public record DecisionRequest(String note) {}

    private final CaseService service;
    private final AuditLog audit;

    public CaseController(CaseService service, AuditLog audit) {
        this.service = service;
        this.audit = audit;
    }

    @PostMapping("/cases")
    public ExceptionCase submit(@RequestBody ClaimException exception, Principal user) {
        return service.process(exception, user.getName());
    }

    @GetMapping("/cases/pending")
    public List<ExceptionCase> pending() {
        return service.pending();
    }

    /** Newest cases first, for the desk's case list. */
    @GetMapping("/cases")
    public List<ExceptionCase> recent(@RequestParam(defaultValue = "50") int limit) {
        return service.recent(limit);
    }

    /** The evidence the resolver and the policy saw for this case. */
    @GetMapping("/cases/{caseId}/evidence")
    public ResponseEntity<List<Evidence>> evidence(@PathVariable String caseId) {
        return ResponseEntity.of(service.find(caseId).map(service::evidence));
    }

    @GetMapping("/cases/{caseId}")
    public ResponseEntity<ExceptionCase> get(@PathVariable String caseId) {
        return ResponseEntity.of(service.find(caseId));
    }

    @GetMapping("/cases/{caseId}/audit")
    public List<AuditEntry> caseAudit(@PathVariable String caseId) {
        return audit.forCase(caseId);
    }

    @PostMapping("/cases/{caseId}/approve")
    public ResponseEntity<?> approve(@PathVariable String caseId, @RequestBody(required = false) DecisionRequest body,
                                     Principal user) {
        return respond(service.approve(caseId, user.getName(), body == null ? null : body.note()));
    }

    @PostMapping("/cases/{caseId}/reject")
    public ResponseEntity<?> reject(@PathVariable String caseId, @RequestBody(required = false) DecisionRequest body,
                                    Principal user) {
        return respond(service.reject(caseId, user.getName(), body == null ? null : body.note()));
    }

    @GetMapping("/audit/verify")
    public Map<String, Object> verify() {
        List<AuditEntry> all = audit.all();
        var broken = AuditChain.firstBreak(all);
        return broken.<Map<String, Object>>map(seq -> Map.of("intact", false, "entries", all.size(), "firstBreak", seq))
                .orElseGet(() -> Map.of("intact", true, "entries", all.size()));
    }


    @ExceptionHandler(CaseService.ConflictException.class)
    ResponseEntity<Map<String, String>> conflict(CaseService.ConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    private static ResponseEntity<?> respond(DecisionResult r) {
        if (r.error() == null) {
            return ResponseEntity.ok(r.result());
        }
        HttpStatus status = switch (r.error()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case NOT_PENDING -> HttpStatus.CONFLICT;
            case SELF_APPROVAL -> HttpStatus.FORBIDDEN;
        };
        return ResponseEntity.status(status).body(Map.of("error", r.error().name()));
    }
}
