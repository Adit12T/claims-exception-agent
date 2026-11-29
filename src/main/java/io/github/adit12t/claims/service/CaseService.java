package io.github.adit12t.claims.service;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.domain.Route;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.policy.ResolutionPolicy.Decision;
import io.github.adit12t.claims.resolve.Evidence;
import io.github.adit12t.claims.resolve.ReferenceData;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.resolve.RuleBasedResolver;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The agent's workflow: gather evidence, ask the resolver, let the policy decide, record everything.
 * A model can only propose; applying an outcome is the policy's call, or a person's.
 */
public class CaseService {

    /** Why a decision on a case was refused. */
    public enum DecisionError { NOT_FOUND, NOT_PENDING, SELF_APPROVAL }

    public record DecisionResult(ExceptionCase result, DecisionError error) {}

    private final ReferenceData reference;
    private final Resolver resolver;
    private final RuleBasedResolver rules = new RuleBasedResolver();
    private final ResolutionPolicy policy;
    private final CaseRepository cases;
    private final AuditLog audit;
    private final Clock clock;

    public CaseService(ReferenceData reference, Resolver resolver, ResolutionPolicy policy, CaseRepository cases,
                       AuditLog audit, Clock clock) {
        this.reference = reference;
        this.resolver = resolver;
        this.policy = policy;
        this.cases = cases;
        this.audit = audit;
        this.clock = clock;
    }

    /** Processes an exception once; submitting the same exception id again returns the existing case. */
    public synchronized ExceptionCase process(ClaimException ex, String submittedBy) {
        String caseId = "CASE-" + ex.id();
        Optional<ExceptionCase> existing = cases.find(caseId);
        if (existing.isPresent()) {
            return existing.get();
        }
        audit.append(caseId, "CASE_CREATED", submittedBy, ex.type() + " on claim " + ex.claimId());
        List<Evidence> evidence = reference.evidenceFor(ex);

        Proposal proposal;
        try {
            proposal = resolver.propose(ex, evidence);
        } catch (RuntimeException e) {
            audit.append(caseId, "RESOLVER_FAILED", resolver.getClass().getSimpleName(), e.getClass().getSimpleName());
            proposal = null;
        }
        Decision decision = proposal == null ? null : policy.decide(ex, evidence, proposal);
        List<String> notes = new ArrayList<>();
        if (decision != null && !decision.valid()) {
            audit.append(caseId, "PROPOSAL_REJECTED", proposal.resolver(), String.join("; ", decision.notes()));
            notes.add("model proposal rejected (" + String.join("; ", decision.notes()) + "); rules used instead");
        }
        if (decision == null || !decision.valid()) {
            proposal = rules.propose(ex, evidence);
            decision = policy.decide(ex, evidence, proposal);
            if (!decision.valid()) {
                throw new IllegalStateException("rule-based proposal broke the policy: " + decision.notes());
            }
        }
        notes.addAll(decision.notes());
        audit.append(caseId, "PROPOSED", proposal.resolver(), proposal.action() + " " + proposal.corrections()
                + " evidence=" + proposal.evidence() + " confidence=" + proposal.confidence());

        CaseStatus status = switch (decision.route()) {
            case AUTO_RESOLVE -> CaseStatus.AUTO_RESOLVED;
            case NEEDS_APPROVAL -> CaseStatus.PENDING_APPROVAL;
            case ESCALATE -> CaseStatus.ESCALATED;
        };
        ExceptionCase c = new ExceptionCase(caseId, ex, proposal, decision.route(), notes, status, submittedBy,
                decision.route() == Route.AUTO_RESOLVE ? "policy" : null, null, clock.instant(),
                decision.route() == Route.AUTO_RESOLVE ? clock.instant() : null);
        cases.save(c);
        audit.append(caseId, "ROUTED", "policy", decision.route() + ": " + String.join("; ", decision.notes()));
        return c;
    }

    public DecisionResult approve(String caseId, String approver, String note) {
        return decide(caseId, approver, note, CaseStatus.APPROVED);
    }

    public DecisionResult reject(String caseId, String approver, String note) {
        return decide(caseId, approver, note, CaseStatus.REJECTED);
    }

    private synchronized DecisionResult decide(String caseId, String approver, String note, CaseStatus outcome) {
        Optional<ExceptionCase> found = cases.find(caseId);
        if (found.isEmpty()) {
            return new DecisionResult(null, DecisionError.NOT_FOUND);
        }
        ExceptionCase c = found.get();
        if (c.status() != CaseStatus.PENDING_APPROVAL) {
            return new DecisionResult(c, DecisionError.NOT_PENDING);
        }
        if (c.createdBy().equals(approver)) {
            audit.append(caseId, "DECISION_REFUSED", approver, "the submitter cannot decide their own case");
            return new DecisionResult(c, DecisionError.SELF_APPROVAL);
        }
        ExceptionCase decided = c.decide(outcome, approver, note, clock.instant());
        cases.save(decided);
        audit.append(caseId, outcome.name(), approver, note == null ? "" : note);
        return new DecisionResult(decided, null);
    }

    public Optional<ExceptionCase> find(String caseId) {
        return cases.find(caseId);
    }

    public List<ExceptionCase> pending() {
        return cases.findByStatus(CaseStatus.PENDING_APPROVAL);
    }
}
