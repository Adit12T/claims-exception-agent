package io.github.adit12t.claims.resolve;

import io.github.adit12t.claims.domain.Action;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.Proposal;

import java.util.List;
import java.util.Map;

/** Deterministic resolver: one rule per exception type. Needs no model, and is the fallback for the LLM. */
public class RuleBasedResolver implements Resolver {

    public static final String NAME = "rule-based";

    @Override
    public Proposal propose(ClaimException ex, List<Evidence> evidence) {
        return switch (ex.type()) {
            case MISSING_NPI -> {
                List<Evidence> active = of(evidence, "PROVIDER").stream()
                        .filter(e -> "true".equals(e.facts().get("active"))).toList();
                yield active.size() == 1
                        ? resubmit("providerNpi", active.get(0).facts().get("npi"), active.get(0),
                                "Exactly one active provider matches the name or tax id.", 0.95)
                        : propose(Action.REJECT_TO_PROVIDER, active.isEmpty()
                                ? "No active provider matches; the provider must supply the NPI."
                                : "Several active providers match; the provider must say which NPI applies.",
                                active, 0.85);
            }
            case INVALID_CODE -> {
                for (Evidence crosswalk : of(evidence, "CODE_CROSSWALK")) {
                    String code = crosswalk.facts().get("procedureCode");
                    var valid = of(evidence, "CODE_VALID").stream()
                            .filter(e -> code.equals(e.facts().get("code"))
                                    && "true".equals(e.facts().get("validOnServiceDate"))).findFirst();
                    if (valid.isPresent()) {
                        yield new Proposal(Action.RESUBMIT_WITH_CORRECTION, Map.of("procedureCode", code),
                                "The code was replaced, and its replacement is valid on the service date.",
                                List.of(crosswalk.id(), valid.get().id()), 0.9, NAME);
                    }
                }
                yield propose(Action.REJECT_TO_PROVIDER, "No valid replacement code; the provider must recode.",
                        of(evidence, "CODE_VALID"), 0.85);
            }
            case ELIGIBILITY_MISMATCH -> {
                var covering = of(evidence, "COVERAGE").stream()
                        .filter(e -> "true".equals(e.facts().get("coversServiceDate"))).toList();
                yield covering.size() == 1 && !covering.get(0).facts().get("planId").equals(ex.planId())
                        ? resubmit("planId", covering.get(0).facts().get("planId"), covering.get(0),
                                "The member had a different plan on the service date.", 0.9)
                        : propose(Action.REJECT_TO_PROVIDER, "No coverage on the service date.", covering, 0.85);
            }
            case DUPLICATE_CLAIM -> {
                var identical = of(evidence, "PAID_CLAIM").stream()
                        .filter(e -> "true".equals(e.facts().get("identical"))).toList();
                yield identical.isEmpty()
                        ? propose(Action.ESCALATE_TO_ADJUSTER,
                                "A similar claim was paid, but it is not identical; an adjuster must compare them.",
                                of(evidence, "PAID_CLAIM"), 0.7)
                        : propose(Action.VOID_DUPLICATE, "An identical claim was already paid.", identical, 0.95);
            }
            case AMOUNT_OVER_LIMIT -> propose(Action.ESCALATE_TO_ADJUSTER,
                    "The amount is above the automatic limit.", of(evidence, "LIMIT"), 1.0);
        };
    }

    private static Proposal resubmit(String field, String value, Evidence cited, String why, double confidence) {
        return new Proposal(Action.RESUBMIT_WITH_CORRECTION, Map.of(field, value), why, List.of(cited.id()),
                confidence, NAME);
    }

    private static Proposal propose(Action action, String why, List<Evidence> cited, double confidence) {
        return new Proposal(action, Map.of(), why, cited.stream().map(Evidence::id).toList(), confidence, NAME);
    }

    private static List<Evidence> of(List<Evidence> evidence, String kind) {
        return evidence.stream().filter(e -> e.kind().equals(kind)).toList();
    }
}
