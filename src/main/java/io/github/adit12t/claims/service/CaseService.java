package io.github.adit12t.claims.service;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.domain.Route;
import io.github.adit12t.claims.guard.InputGuard;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.policy.ResolutionPolicy.Decision;
import io.github.adit12t.claims.resolve.Evidence;
import io.github.adit12t.claims.resolve.ReferenceData;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.resolve.RuleBasedResolver;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The agent's workflow: gather evidence, ask the resolver, let the policy decide, record everything.
 * A model can only propose; applying an outcome is the policy's call, or a person's.
 */
public class CaseService {

    /** Why a decision on a case was refused. */
    public enum DecisionError { NOT_FOUND, NOT_PENDING, SELF_APPROVAL }

    public record DecisionResult(ExceptionCase result, DecisionError error) {}

    /** The exception id was processed before with different data. Returning the old case would hide that. */
    public static final class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }

    private final ReferenceData reference;
    private final Resolver resolver;
    private final RuleBasedResolver rules = new RuleBasedResolver();
    private final ResolutionPolicy policy;
    private final CaseRepository cases;
    private final AuditLog audit;
    private final Clock clock;
    private final InputGuard guard = new InputGuard();
    private final MeterRegistry meters;

    public CaseService(ReferenceData reference, Resolver resolver, ResolutionPolicy policy, CaseRepository cases,
                       AuditLog audit, Clock clock) {
        this(reference, resolver, policy, cases, audit, clock, new SimpleMeterRegistry());
    }

    public CaseService(ReferenceData reference, Resolver resolver, ResolutionPolicy policy, CaseRepository cases,
                       AuditLog audit, Clock clock, MeterRegistry meters) {
        this.reference = reference;
        this.resolver = resolver;
        this.policy = policy;
        this.cases = cases;
        this.audit = audit;
        this.clock = clock;
        this.meters = meters;
    }

    /** Counts per status, for the desk's dashboard. */
    public Map<CaseStatus, Long> countByStatus() {
        Map<CaseStatus, Long> counts = new EnumMap<>(CaseStatus.class);
        for (CaseStatus s : CaseStatus.values()) {
            counts.put(s, 0L);
        }
        counts.putAll(cases.countByStatus());
        return counts;
    }

    public List<ExceptionCase> recent(int limit) {
        return cases.recent(Math.max(1, Math.min(limit, 200)));
    }

    public List<Evidence> evidence(ExceptionCase c) {
        return reference.evidenceFor(c.exception());
    }

    /** Processes an exception once; submitting the same exception id again returns the existing case. */
    public synchronized ExceptionCase process(ClaimException ex, String submittedBy) {
        Timer.Sample timer = Timer.start(meters);
        ExceptionCase c = doProcess(ex, submittedBy);
        timer.stop(meters.timer("desk.process", "type", ex.type().name()));
        return c;
    }

    private ExceptionCase doProcess(ClaimException ex, String submittedBy) {
        String caseId = "CASE-" + ex.id();
        Optional<ExceptionCase> existing = cases.find(caseId);
        if (existing.isPresent()) {
            if (!sameData(existing.get().exception(), ex)) {
                audit.append(caseId, "REPLAY_REFUSED", submittedBy, "same exception id, different data");
                throw new ConflictException("exception " + ex.id() + " was already processed with different data");
            }
            return existing.get();
        }
        audit.append(caseId, "CASE_CREATED", submittedBy, ex.type() + " on claim " + ex.claimId());
        List<Evidence> evidence = reference.evidenceFor(ex);
        List<String> notes = new ArrayList<>();

        // Tripwire: instruction-like or hidden text in claim fields. The model never sees such a case,
        // and a person always reviews it.
        List<String> flags = guard.screen(ex);
        if (!flags.isEmpty()) {
            audit.append(caseId, "INPUT_FLAGGED", "guard", String.join("; ", flags));
            meters.counter("desk.input.flagged").increment();
            notes.add("input flagged (" + String.join("; ", flags) + "): rules only, a person must review");
        }
        Proposal proposal = null;
        if (flags.isEmpty()) {
            try {
                proposal = resolver.propose(ex, evidence);
            } catch (RuntimeException e) {
                audit.append(caseId, "RESOLVER_FAILED", resolver.getClass().getSimpleName(), e.getClass().getSimpleName());
                meters.counter("desk.fallbacks", "reason", "resolver_failed").increment();
            }
        }
        Decision decision = proposal == null ? null : policy.decide(ex, evidence, proposal);
        if (decision != null && !decision.valid()) {
            audit.append(caseId, "PROPOSAL_REJECTED", proposal.resolver(), String.join("; ", decision.notes()));
            meters.counter("desk.fallbacks", "reason", "contract_violation").increment();
            notes.add("model proposal rejected (" + String.join("; ", decision.notes()) + "); rules used instead");
        }
        if (decision == null || !decision.valid()) {
            proposal = rules.propose(ex, evidence);
            decision = policy.decide(ex, evidence, proposal);
            if (!decision.valid()) {
                throw new IllegalStateException("rule-based proposal broke the policy: " + decision.notes());
            }
        }
        Route route = decision.route();
        notes.addAll(decision.notes());
        if (!flags.isEmpty() && route == Route.AUTO_RESOLVE) {
            route = Route.NEEDS_APPROVAL;
            notes.add("automatic resolution withheld because the input was flagged");
        }
        audit.append(caseId, "PROPOSED", proposal.resolver(), proposal.action() + " " + proposal.corrections()
                + " evidence=" + proposal.evidence() + " confidence=" + proposal.confidence());

        CaseStatus status = switch (route) {
            case AUTO_RESOLVE -> CaseStatus.AUTO_RESOLVED;
            case NEEDS_APPROVAL -> CaseStatus.PENDING_APPROVAL;
            case ESCALATE -> CaseStatus.ESCALATED;
        };
        ExceptionCase c = new ExceptionCase(caseId, ex, proposal, route, notes, status, submittedBy,
                route == Route.AUTO_RESOLVE ? "policy" : null, null, clock.instant(),
                route == Route.AUTO_RESOLVE ? clock.instant() : null);
        cases.save(c);
        audit.append(caseId, "ROUTED", "policy", route + ": " + String.join("; ", notes));
        meters.counter("desk.cases", "route", route.name(), "resolver", proposal.resolver(), "type", ex.type().name())
                .increment();
        return c;
    }

    /** Equal except for the scale of the amount (90.0 and 90.00 are the same amount). */
    static boolean sameData(ClaimException a, ClaimException b) {
        return a.amount().compareTo(b.amount()) == 0
                && Objects.equals(a, new ClaimException(b.id(), b.claimId(), b.type(), b.memberId(), b.planId(),
                        b.providerName(), b.providerTaxId(), b.providerNpi(), b.procedureCode(), b.serviceDate(),
                        a.amount()));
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
        if (note != null && (note.length() > 500 || note.chars().anyMatch(Character::isISOControl))) {
            throw new IllegalArgumentException("note must be at most 500 characters without control characters");
        }
        ExceptionCase decided = c.decide(outcome, approver, note, clock.instant());
        cases.save(decided);
        meters.counter("desk.decisions", "outcome", outcome.name()).increment();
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
