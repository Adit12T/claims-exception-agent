package io.github.adit12t.claims.intake;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.domain.ExceptionType;
import io.github.adit12t.claims.intake.X12ClaimParser.ParseError;
import io.github.adit12t.claims.intake.X12ClaimParser.ParsedClaim;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.Ledger;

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
    private final Ledger ledger;

    public IntakeService(ClaimTriage triage, CaseService cases, AuditLog audit, Ledger ledger) {
        this.triage = triage;
        this.cases = cases;
        this.audit = audit;
        this.ledger = ledger;
    }

    /** The whole file in one call. For a large file use an intake job, which survives a restart. */
    public Report ingest(String x12, String submittedBy) {
        Report report = report(x12, submittedBy);
        ledger.run(() -> recordIngested(report, submittedBy));
        return report;
    }

    public int countClaims(String x12) {
        return parser.parse(x12).claims().size();
    }

    /**
     * Opens the cases for claims {@code from} (inclusive) to {@code to} (exclusive). Safe to repeat: a claim that
     * already has a case keeps it.
     */
    public void openCases(String x12, String submittedBy, int from, int to, Runnable afterEach) {
        List<ParsedClaim> claims = parser.parse(x12).claims();
        for (ParsedClaim c : claims.subList(from, Math.min(to, claims.size()))) {
            open(c, submittedBy, new ArrayList<>(), new ArrayList<>());
            afterEach.run();
        }
    }

    /** The report for a file. Opens any case that is still missing, so the report is always complete. */
    public Report report(String x12, String submittedBy) {
        X12ClaimParser.Result parsed = parser.parse(x12);
        List<ParseError> errors = new ArrayList<>(parsed.errors());
        List<Raised> raised = new ArrayList<>();
        int clean = 0;
        for (ParsedClaim c : parsed.claims()) {
            if (!open(c, submittedBy, raised, errors)) {
                clean++;
            }
        }
        return new Report(parsed.segments(), parsed.claims().size(), clean, raised, errors);
    }

    /** Call inside {@link Ledger#run}, with whatever else must be stored at the same moment. */
    public void recordIngested(Report r, String submittedBy) {
        audit.append("INTAKE", "X12_INGESTED", submittedBy, "segments=" + r.segments() + " claims=" + r.claimsRead()
                + " clean=" + r.clean() + " exceptions=" + r.exceptions().size() + " errors=" + r.errors().size());
    }

    /** Returns false for a clean claim, which needs no case. */
    private boolean open(ParsedClaim c, String submittedBy, List<Raised> raised, List<ParseError> errors) {
        Optional<ExceptionType> type = triage.classify(c);
        if (type.isEmpty()) {
            return false;
        }
        try {
            ClaimException ex = new ClaimException("X12-" + c.claimId(), c.claimId(), type.get(), c.memberId(),
                    c.planId(), c.providerName(), c.providerTaxId(), c.providerNpi() == null ? "" : c.providerNpi(),
                    c.procedureCode(), c.serviceDate(), c.amount());
            ExceptionCase result = cases.process(ex, submittedBy);
            raised.add(new Raised(c.claimId(), type.get(), result.caseId(), result.status().name(), result.route().name()));
        } catch (IllegalArgumentException | CaseService.ConflictException e) {
            errors.add(new ParseError(0, c.claimId(), e.getMessage()));
        }
        return true;
    }
}
