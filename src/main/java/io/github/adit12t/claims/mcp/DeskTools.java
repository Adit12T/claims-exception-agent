package io.github.adit12t.claims.mcp;

import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.resolve.Evidence;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.web.DeskController;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MCP tools for other agents (for example a team's assistant that answers "what is waiting for me?").
 *
 * <p>Every tool is read-only, by design: an agent can look at the desk, but only a person in the approver role
 * can change a case, through the REST API. Member ids are masked in every result (data minimisation, OWASP MCP
 * Top 10 "context over-sharing"). The {@code /mcp} endpoint needs the same authentication as the REST API.
 */
@Component
public class DeskTools {

    private static final Pattern CASE_ID = Pattern.compile("CASE-[A-Za-z0-9-]{1,40}");

    /** A case as an agent sees it: no member id, no free-text notes from people. */
    public record CaseView(String caseId, String claimId, String type, String status, String route, String action,
                           Map<String, String> corrections, List<String> citedEvidence, double confidence,
                           String resolver, List<String> policyNotes, String member, String providerName,
                           LocalDate serviceDate, BigDecimal amount, String decidedBy) {

        static CaseView of(ExceptionCase c) {
            var p = c.proposal();
            var ex = c.exception();
            return new CaseView(c.caseId(), ex.claimId(), ex.type().name(), c.status().name(), c.route().name(),
                    p.action().name(), p.corrections(), p.evidence(), p.confidence(), p.resolver(), c.policyNotes(),
                    mask(ex.memberId()), ex.providerName(), ex.serviceDate(), ex.amount(), c.decidedBy());
        }
    }

    public record EvidenceView(String id, String kind, String text) {}

    private final CaseService service;
    private final AuditLog audit;
    private final Resolver resolver;

    public DeskTools(CaseService service, AuditLog audit, Resolver resolver) {
        this.service = service;
        this.audit = audit;
        this.resolver = resolver;
    }

    @McpTool(name = "list_pending_cases",
            description = "Lists claim exception cases that wait for a human approver, oldest first. Read-only.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public List<CaseView> listPendingCases() {
        return service.pending().stream().map(CaseView::of).toList();
    }

    @McpTool(name = "get_case",
            description = "Returns one claim exception case with its proposal, route and policy notes. Read-only.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public CaseView getCase(@McpToolParam(description = "Case id, for example CASE-X-001", required = true) String caseId) {
        return service.find(checked(caseId)).map(CaseView::of)
                .orElseThrow(() -> new IllegalArgumentException("no case " + caseId));
    }

    @McpTool(name = "get_case_evidence",
            description = "Returns the reference-data evidence (E1, E2, ...) behind a case's proposal. Read-only.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public List<EvidenceView> getCaseEvidence(
            @McpToolParam(description = "Case id, for example CASE-X-001", required = true) String caseId) {
        ExceptionCase c = service.find(checked(caseId)).orElseThrow(() -> new IllegalArgumentException("no case " + caseId));
        String member = c.exception().memberId();
        return service.evidence(c).stream()
                .map((Evidence e) -> new EvidenceView(e.id(), e.kind(),
                        member.length() < 3 ? e.text() : e.text().replace(member, mask(member))))
                .toList();
    }

    @McpTool(name = "desk_overview",
            description = "Returns queue counts, automatic-resolution rate, human override rate and whether the audit chain is intact. Read-only.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public Map<String, Object> deskOverview() {
        return DeskController.overview(service, audit, resolver);
    }

    @McpTool(name = "verify_audit_chain",
            description = "Checks the hash-chained audit log. Returns intact=true, or the first broken entry. Read-only.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true))
    public Map<String, Object> verifyAuditChain() {
        var all = audit.all();
        return AuditChain.firstBreak(all).<Map<String, Object>>map(seq -> Map.of("intact", false, "firstBreak", seq))
                .orElseGet(() -> Map.of("intact", true, "entries", all.size()));
    }

    static String mask(String memberId) {
        if (memberId == null || memberId.isEmpty()) {
            return "";
        }
        return memberId.length() <= 2 ? "**" : memberId.substring(0, 2) + "*".repeat(memberId.length() - 2);
    }

    private static String checked(String caseId) {
        if (caseId == null || !CASE_ID.matcher(caseId).matches()) {
            throw new IllegalArgumentException("case id must look like CASE-X-001");
        }
        return caseId;
    }
}
