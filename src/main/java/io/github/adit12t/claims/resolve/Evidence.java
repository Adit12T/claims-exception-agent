package io.github.adit12t.claims.resolve;

import java.util.Map;

/**
 * One fact from reference data, numbered E1, E2, ... for a single exception. A proposal must cite the
 * evidence it relies on, and the policy checks that the cited facts really support it.
 *
 * @param kind  PROVIDER, CODE_CROSSWALK, CODE_VALID, COVERAGE, PAID_CLAIM, LIMIT
 * @param facts the values a correction may use, for example {@code npi=1234567893}
 */
public record Evidence(String id, String kind, String text, Map<String, String> facts) {

    public Evidence {
        facts = facts == null ? Map.of() : Map.copyOf(facts);
    }
}
