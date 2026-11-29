package io.github.adit12t.claims.policy;

import io.github.adit12t.claims.domain.Action;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionType;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.domain.Route;
import io.github.adit12t.claims.resolve.Evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides where a proposal goes. It trusts no resolver: every correction is checked again against the
 * evidence, here, in code.
 *
 * <ul>
 *   <li><b>Automatic</b> only for a resubmission whose every corrected field is verified by reference data,
 *       within the amount limit, with confidence at or above the minimum.</li>
 *   <li><b>Approval</b> for anything else that changes the claim: a rejection, voiding a duplicate, or a
 *       correction the policy could not verify.</li>
 *   <li><b>Escalation</b> when the resolver asks for it, and always for amounts over the limit.</li>
 * </ul>
 * A proposal that breaks the contract (unknown evidence, a field it may not change, an action that does
 * not fit the exception) is {@link Decision#valid() invalid}; the caller then falls back to the rules.
 */
public final class ResolutionPolicy {

    /** The fields a correction may change, per exception type. */
    static final Map<ExceptionType, Set<String>> CORRECTABLE = Map.of(
            ExceptionType.MISSING_NPI, Set.of("providerNpi"),
            ExceptionType.INVALID_CODE, Set.of("procedureCode"),
            ExceptionType.ELIGIBILITY_MISMATCH, Set.of("planId"));

    public record Decision(boolean valid, Route route, List<String> notes) {
        public Decision {
            notes = List.copyOf(notes);
        }
    }

    private final double minConfidence;

    public ResolutionPolicy(double minConfidence) {
        this.minConfidence = minConfidence;
    }

    public Decision decide(ClaimException ex, List<Evidence> evidence, Proposal p) {
        List<String> violations = contractViolations(ex, evidence, p);
        if (!violations.isEmpty()) {
            return new Decision(false, Route.NEEDS_APPROVAL, violations);
        }
        boolean withinLimit = evidence.stream()
                .anyMatch(e -> e.kind().equals("LIMIT") && "true".equals(e.facts().get("withinLimit")));
        List<String> notes = new ArrayList<>();
        if (ex.type() == ExceptionType.AMOUNT_OVER_LIMIT || p.action() == Action.ESCALATE_TO_ADJUSTER) {
            notes.add(ex.type() == ExceptionType.AMOUNT_OVER_LIMIT ? "amount over the limit: always an adjuster"
                    : "resolver asked for an adjuster");
            return new Decision(true, Route.ESCALATE, notes);
        }
        if (p.action() != Action.RESUBMIT_WITH_CORRECTION) {
            notes.add(p.action() + " changes the claim's outcome: a person must approve it");
            return new Decision(true, Route.NEEDS_APPROVAL, notes);
        }
        List<String> unverified = unverifiedCorrections(ex, evidence, p);
        notes.addAll(unverified);
        if (!withinLimit) {
            notes.add("amount " + ex.amount() + " is above the automatic limit");
        }
        if (p.confidence() < minConfidence) {
            notes.add("confidence " + p.confidence() + " is below " + minConfidence);
        }
        if (notes.isEmpty()) {
            notes.add("every correction verified against reference data");
            return new Decision(true, Route.AUTO_RESOLVE, notes);
        }
        return new Decision(true, Route.NEEDS_APPROVAL, notes);
    }

    private static List<String> contractViolations(ClaimException ex, List<Evidence> evidence, Proposal p) {
        List<String> errors = new ArrayList<>();
        if (p == null || p.action() == null) {
            return List.of("no action proposed");
        }
        if (Double.isNaN(p.confidence()) || p.confidence() < 0 || p.confidence() > 1) {
            errors.add("confidence must be between 0 and 1");
        }
        Set<String> ids = new java.util.HashSet<>();
        evidence.forEach(e -> ids.add(e.id()));
        p.evidence().stream().filter(id -> !ids.contains(id)).forEach(id -> errors.add("unknown evidence " + id));
        if (p.action() == Action.RESUBMIT_WITH_CORRECTION) {
            Set<String> allowed = CORRECTABLE.getOrDefault(ex.type(), Set.of());
            if (allowed.isEmpty()) {
                errors.add(ex.type() + " cannot be resolved by a correction");
            } else if (p.corrections().isEmpty()) {
                errors.add("a resubmission must name the corrected fields");
            }
            p.corrections().keySet().stream().filter(f -> !allowed.contains(f))
                    .forEach(f -> errors.add("field " + f + " may not be changed for " + ex.type()));
        } else if (!p.corrections().isEmpty()) {
            errors.add("only a resubmission may carry corrections");
        }
        if (p.action() == Action.VOID_DUPLICATE && ex.type() != ExceptionType.DUPLICATE_CLAIM) {
            errors.add("only a duplicate claim may be voided");
        }
        return errors;
    }

    /** Checks each corrected value against the evidence, whatever the resolver cited. */
    private static List<String> unverifiedCorrections(ClaimException ex, List<Evidence> evidence, Proposal p) {
        List<String> notes = new ArrayList<>();
        p.corrections().forEach((field, value) -> {
            boolean ok = switch (field) {
                case "providerNpi" -> {
                    List<Evidence> active = evidence.stream().filter(e -> e.kind().equals("PROVIDER")
                            && "true".equals(e.facts().get("active"))).toList();
                    yield active.size() == 1 && value.equals(active.get(0).facts().get("npi"));
                }
                case "procedureCode" -> evidence.stream().anyMatch(e -> e.kind().equals("CODE_CROSSWALK")
                        && value.equals(e.facts().get("procedureCode")))
                        && evidence.stream().anyMatch(e -> e.kind().equals("CODE_VALID")
                        && value.equals(e.facts().get("code")) && "true".equals(e.facts().get("validOnServiceDate")));
                case "planId" -> !value.equals(ex.planId()) && evidence.stream().anyMatch(e -> e.kind().equals("COVERAGE")
                        && value.equals(e.facts().get("planId")) && "true".equals(e.facts().get("coversServiceDate")));
                default -> false;
            };
            if (!ok) {
                notes.add("correction " + field + "=" + value + " is not supported by reference data");
            }
        });
        return notes;
    }
}
