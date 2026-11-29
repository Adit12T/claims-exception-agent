package io.github.adit12t.claims;

import io.github.adit12t.claims.domain.Action;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.domain.Route;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.policy.ResolutionPolicy.Decision;
import io.github.adit12t.claims.resolve.Evidence;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The policy must hold even when the resolver is wrong or hostile. */
class ResolutionPolicyTest {

    private final ResolutionPolicy policy = new ResolutionPolicy(0.8);

    private Decision decide(String caseId, Proposal p) {
        ClaimException ex = Fixtures.byId(caseId);
        List<Evidence> evidence = Fixtures.reference().evidenceFor(ex);
        return policy.decide(ex, evidence, p);
    }

    private static Proposal resubmit(String field, String value, double confidence) {
        return new Proposal(Action.RESUBMIT_WITH_CORRECTION, Map.of(field, value), "model says so", List.of("E1"),
                confidence, "test");
    }

    @Test
    void verifiedCorrectionIsAutomatic() {
        Decision d = decide("X-001", resubmit("providerNpi", "1999000011", 0.95));
        assertTrue(d.valid());
        assertEquals(Route.AUTO_RESOLVE, d.route());
    }

    @Test
    void inventedNpiIsNeverAutomatic() {
        Decision d = decide("X-001", resubmit("providerNpi", "1999000099", 0.99));
        assertTrue(d.valid());
        assertEquals(Route.NEEDS_APPROVAL, d.route());
        assertTrue(d.notes().get(0).contains("not supported"));
    }

    @Test
    void inactiveProviderNpiIsNeverAutomatic() {
        Decision d = decide("X-003", resubmit("providerNpi", "1999000033", 0.99));
        assertEquals(Route.NEEDS_APPROVAL, d.route());
    }

    @Test
    void lowConfidenceNeedsApproval() {
        assertEquals(Route.NEEDS_APPROVAL, decide("X-001", resubmit("providerNpi", "1999000011", 0.5)).route());
    }

    @Test
    void overLimitCorrectionNeedsApproval() {
        assertEquals(Route.NEEDS_APPROVAL, decide("X-002", resubmit("providerNpi", "1999000022", 0.95)).route());
    }

    @Test
    void changingAFieldOutsideTheAllowListIsInvalid() {
        Decision d = decide("X-001", resubmit("amount", "10.00", 0.95));
        assertFalse(d.valid());
    }

    @Test
    void citingEvidenceThatDoesNotExistIsInvalid() {
        Proposal p = new Proposal(Action.RESUBMIT_WITH_CORRECTION, Map.of("providerNpi", "1999000011"), "x",
                List.of("E42"), 0.95, "test");
        assertFalse(decide("X-001", p).valid());
    }

    @Test
    void voidingANonDuplicateIsInvalid() {
        Proposal p = new Proposal(Action.VOID_DUPLICATE, Map.of(), "x", List.of(), 0.95, "test");
        assertFalse(decide("X-001", p).valid());
    }

    @Test
    void amountOverLimitAlwaysEscalatesEvenIfTheModelSaysReject() {
        Proposal p = new Proposal(Action.REJECT_TO_PROVIDER, Map.of(), "x", List.of(), 0.99, "test");
        assertEquals(Route.ESCALATE, decide("X-019", p).route());
    }

    @Test
    void confidenceOutsideZeroToOneIsInvalid() {
        assertFalse(decide("X-001", resubmit("providerNpi", "1999000011", 7)).valid());
    }

    @Test
    void sameBlankPlanIsNotACorrection() {
        // Resubmitting with the plan the claim already has fixes nothing.
        assertEquals(Route.NEEDS_APPROVAL, decide("X-016", resubmit("planId", "PLAN-B", 0.95)).route());
    }
}
