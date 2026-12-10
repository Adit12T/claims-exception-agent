package io.github.adit12t.claims.web;

import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.AuditEntry;
import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.service.CaseService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only views for the desk UI: who is signed in, and the numbers an operations lead watches. */
@RestController
public class DeskController {

    private final CaseService service;
    private final AuditLog audit;
    private final Resolver resolver;

    public DeskController(CaseService service, AuditLog audit, Resolver resolver) {
        this.service = service;
        this.audit = audit;
        this.resolver = resolver;
    }

    @GetMapping("/me")
    public Map<String, Object> me(Authentication auth) {
        return Map.of("user", auth.getName(), "roles",
                auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).filter(a -> a.startsWith("ROLE_"))
                        .sorted().toList());
    }

    @GetMapping("/desk/overview")
    public Map<String, Object> overview() {
        return overview(service, audit, resolver);
    }

    /** Shared with the MCP tools, so both report the same numbers. */
    public static Map<String, Object> overview(CaseService service, AuditLog audit, Resolver resolver) {
        Map<CaseStatus, Long> counts = service.countByStatus();
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        long auto = counts.get(CaseStatus.AUTO_RESOLVED);
        long approved = counts.get(CaseStatus.APPROVED);
        long rejected = counts.get(CaseStatus.REJECTED);
        List<AuditEntry> entries = audit.all();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("resolver", resolver.getClass().getSimpleName());
        out.put("cases", total);
        out.put("byStatus", counts);
        out.put("autoResolvedRate", total == 0 ? 0.0 : round((double) auto / total));
        // Share of human decisions that turned the proposal down: the signal that the resolver needs work.
        out.put("humanOverrideRate", approved + rejected == 0 ? 0.0 : round((double) rejected / (approved + rejected)));
        out.put("modelFallbacks", entries.stream().filter(e -> e.event().equals("PROPOSAL_REJECTED")
                || e.event().equals("RESOLVER_FAILED")).count());
        out.put("inputsFlagged", entries.stream().filter(e -> e.event().equals("INPUT_FLAGGED")).count());
        out.put("selfApprovalsRefused", entries.stream().filter(e -> e.event().equals("DECISION_REFUSED")).count());
        out.put("auditEntries", entries.size());
        out.put("auditIntact", AuditChain.firstBreak(entries).isEmpty());
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
