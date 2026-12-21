package io.github.adit12t.claims.intake;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.domain.ExceptionType;
import io.github.adit12t.claims.intake.X12ClaimParser.ParseError;
import io.github.adit12t.claims.intake.X12ClaimParser.ParsedClaim;
import io.github.adit12t.claims.service.CaseService;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns a partner's X12 file into cases: parse, triage with rules, and send only the exceptions to the
 * {@link CaseService}. Clean claims are counted and pass straight through.
 */
public class IntakeService {

    /** One exception raised by the file and the case it became. */
    public record Raised(String claimId, ExceptionType type, String caseId, String status, String route) {}

    public record Report(int segments, int claimsRead, int clean, List<Raised> exceptions, List<ParseError> errors) {
        public Report {
            exceptions = List.copyOf(exceptions);
            errors = List.copyOf(errors);
        }
    }

    private final X12ClaimParser parser = new X12ClaimParser();
    private final ClaimTriage triage;
    private final CaseService cases;
    private final AuditLog audit;

    public IntakeService(ClaimTriage triage, CaseService cases, AuditLog audit) {
        this.triage = triage;
        this.cases = cases;
        this.audit = audit;
    }

    public Report ingest(String x12, String submittedBy) {
        X12ClaimParser.Result parsed = parser.parse(x12);
        List<ParseError> errors = new ArrayList<>(parsed.errors());
        List<Raised> raised = new ArrayList<>();
        int clean = 0;
        for (ParsedClaim c : parsed.claims()) {
            Optional<ExceptionType> type = triage.classify(c);
            if (type.isEmpty()) {
                clean++;
                continue;
            }
            try {
                ClaimException ex = new ClaimException("X12-" + c.claimId(), c.claimId(), type.get(), c.memberId(),
                        c.planId(), c.providerName(), c.providerTaxId(), c.providerNpi() == null ? "" : c.providerNpi(),
                        c.procedureCode(), c.serviceDate(), c.amount());
                ExceptionCase result = cases.process(ex, submittedBy);
                raised.add(new Raised(c.claimId(), type.get(), result.caseId(), result.status().name(),
                        result.route().name()));
            } catch (IllegalArgumentException | CaseService.ConflictException e) {
                errors.add(new ParseError(0, c.claimId(), e.getMessage()));
            }
        }
        audit.append("INTAKE", "X12_INGESTED", submittedBy, "segments=" + parsed.segments() + " claims="
                + parsed.claims().size() + " clean=" + clean + " exceptions=" + raised.size() + " errors=" + errors.size());
        return new Report(parsed.segments(), parsed.claims().size(), clean, raised, errors);
    }
}
