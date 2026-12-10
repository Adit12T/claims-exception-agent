package io.github.adit12t.claims.mcp;

import io.github.adit12t.claims.Fixtures;
import io.github.adit12t.claims.audit.InMemoryAuditLog;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.InMemoryCaseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeskToolsTest {

    private final InMemoryAuditLog audit = new InMemoryAuditLog(Clock.systemUTC());
    private final CaseService service = new CaseService(Fixtures.reference(), new RuleBasedResolver(),
            new ResolutionPolicy(0.8), new InMemoryCaseRepository(), audit, Clock.systemUTC());
    private final DeskTools tools = new DeskTools(service, audit, new RuleBasedResolver());

    @Test
    void everyToolIsDeclaredReadOnly() {
        Method[] annotated = Arrays.stream(DeskTools.class.getMethods())
                .filter(m -> m.isAnnotationPresent(McpTool.class)).toArray(Method[]::new);
        assertEquals(5, annotated.length);
        for (Method m : annotated) {
            McpTool t = m.getAnnotation(McpTool.class);
            assertTrue(t.annotations().readOnlyHint(), t.name());
            assertFalse(t.annotations().destructiveHint(), t.name());
            assertFalse(t.name().matches(".*(approve|reject|void|update|delete|create|submit).*"), t.name());
        }
    }

    @Test
    void memberIdsAreMaskedInEveryResult() {
        service.process(Fixtures.byId("X-017"), "analyst");
        var view = tools.getCase("CASE-X-017");
        assertEquals("M1***", view.member());
        assertTrue(tools.getCaseEvidence("CASE-X-017").stream().noneMatch(e -> e.text().contains("M1003")));
        assertEquals(1, tools.listPendingCases().size());
        assertEquals(true, tools.verifyAuditChain().get("intact"));
    }

    @Test
    void caseIdsAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> tools.getCase("../../etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> tools.getCase("CASE-none"));
    }
}
