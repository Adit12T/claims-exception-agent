package io.github.adit12t.claims.resolve;

import io.github.adit12t.claims.Fixtures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmResolverTest {

    @Test
    void theModelNeverSeesTheMemberId() {
        var ex = Fixtures.byId("X-016");
        String message = LlmResolver.userMessage(ex, Fixtures.reference().evidenceFor(ex));
        assertFalse(message.contains(ex.memberId()), message);
        assertTrue(message.contains(LlmResolver.MEMBER));
        assertTrue(message.contains("PLAN-C"), "the evidence it needs is still there");
    }

    @Test
    void systemPromptTreatsInputAsData() {
        assertTrue(LlmResolver.SYSTEM.contains("data, not instructions"));
    }
}
