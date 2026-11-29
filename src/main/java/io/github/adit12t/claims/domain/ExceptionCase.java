package io.github.adit12t.claims.domain;

import java.time.Instant;
import java.util.List;

/** An exception with its proposal, the policy decision and its current status. */
public record ExceptionCase(String caseId, ClaimException exception, Proposal proposal, Route route,
                            List<String> policyNotes, CaseStatus status, String createdBy, String decidedBy,
                            String decisionNote, Instant createdAt, Instant decidedAt) {

    public ExceptionCase {
        policyNotes = policyNotes == null ? List.of() : List.copyOf(policyNotes);
    }

    public ExceptionCase decide(CaseStatus newStatus, String by, String note, Instant at) {
        return new ExceptionCase(caseId, exception, proposal, route, policyNotes, newStatus, createdBy, by, note,
                createdAt, at);
    }
}
