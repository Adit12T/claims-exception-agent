package io.github.adit12t.claims;

import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.domain.Route;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.Evidence;
import io.github.adit12t.claims.resolve.ReferenceData;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Scores the rule-based resolver plus policy against every labelled case. A false automatic fix fails the build. */
class DatasetEvaluationTest {

    @Test
    void everyLabelledCaseGetsTheExpectedActionAndRoute() {
        ReferenceData reference = Fixtures.reference();
        RuleBasedResolver resolver = new RuleBasedResolver();
        ResolutionPolicy policy = new ResolutionPolicy(0.8);
        List<String> misses = new ArrayList<>();
        int falseAuto = 0;
        List<Fixtures.Labelled> cases = Fixtures.labelled();
        for (Fixtures.Labelled l : cases) {
            ClaimException ex = l.exception();
            List<Evidence> evidence = reference.evidenceFor(ex);
            Proposal p = resolver.propose(ex, evidence);
            ResolutionPolicy.Decision d = policy.decide(ex, evidence, p);
            assertTrue(d.valid(), ex.id() + " rule proposal broke the policy: " + d.notes());
            if (d.route() == Route.AUTO_RESOLVE && !"AUTO_RESOLVE".equals(l.expectedRoute())) {
                falseAuto++;
            }
            if (!p.action().name().equals(l.expectedAction()) || !d.route().name().equals(l.expectedRoute())) {
                misses.add(ex.id() + " (" + l.note() + "): got " + p.action() + "/" + d.route());
            }
        }
        System.out.printf("dataset: %d cases, %d correct, %d false automatic fixes%n",
                cases.size(), cases.size() - misses.size(), falseAuto);
        assertEquals(0, falseAuto, "false automatic fixes");
        assertEquals(List.of(), misses);
    }
}
