package io.github.adit12t.claims.domain;

import java.util.List;
import java.util.Map;

/**
 * A resolver's suggestion. It is only a suggestion: {@code policy.ResolutionPolicy} re-checks it against
 * reference data and decides whether it may be applied automatically, needs approval, or is escalated.
 *
 * @param corrections field name to new value, only for {@link Action#RESUBMIT_WITH_CORRECTION}
 * @param evidence    ids of the evidence items (E1, E2, ...) the proposal relies on
 * @param confidence  0.0 to 1.0, as reported by the resolver
 */
public record Proposal(Action action, Map<String, String> corrections, String rationale,
                       List<String> evidence, double confidence, String resolver) {

    public Proposal {
        corrections = corrections == null ? Map.of() : Map.copyOf(corrections);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        rationale = rationale == null ? "" : rationale;
    }
}
