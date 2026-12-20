package io.github.adit12t.claims;

import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.InMemoryAuditLog;
import io.github.adit12t.claims.domain.Action;
import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ClaimException;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.domain.Proposal;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.CaseService.DecisionError;
import io.github.adit12t.claims.service.InMemoryCaseRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaseServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private final InMemoryAuditLog audit = new InMemoryAuditLog(clock);

    private CaseService service(Resolver resolver) {
        return new CaseService(Fixtures.reference(), resolver, new ResolutionPolicy(0.8),
                new InMemoryCaseRepository(), audit, clock);
    }

    @Test
    void verifiedFixIsAutoResolvedAndAudited() {
        ExceptionCase c = service(new RuleBasedResolver()).process(Fixtures.byId("X-001"), "analyst");
        assertEquals(CaseStatus.AUTO_RESOLVED, c.status());
        assertEquals("1999000011", c.proposal().corrections().get("providerNpi"));
        assertEquals(List.of("CASE_CREATED", "PROPOSED", "ROUTED"),
                audit.forCase(c.caseId()).stream().map(e -> e.event()).toList());
        assertTrue(AuditChain.firstBreak(audit.all()).isEmpty());
    }

    @Test
    void submitterCannotApproveTheirOwnCase() {
        CaseService s = service(new RuleBasedResolver());
        ExceptionCase c = s.process(Fixtures.byId("X-003"), "analyst");
        assertEquals(CaseStatus.PENDING_APPROVAL, c.status());
        assertEquals(DecisionError.SELF_APPROVAL, s.approve(c.caseId(), "analyst", "ok").error());
        var ok = s.approve(c.caseId(), "approver", "provider confirmed inactive");
        assertNull(ok.error());
        assertEquals(CaseStatus.APPROVED, ok.result().status());
        assertEquals(DecisionError.NOT_PENDING, s.reject(c.caseId(), "approver", "again").error());
        assertEquals(DecisionError.NOT_FOUND, s.approve("CASE-nope", "approver", "").error());
    }

    @Test
    void sameExceptionTwiceReturnsTheSameCase() {
        CaseService s = service(new RuleBasedResolver());
        ExceptionCase first = s.process(Fixtures.byId("X-008"), "analyst");
        assertEquals(first, s.process(Fixtures.byId("X-008"), "analyst"));
        assertEquals(3, audit.forCase(first.caseId()).size());
    }

    @Test
    void sameExceptionIdWithOtherDataIsAConflict() {
        CaseService s = service(new RuleBasedResolver());
        ClaimException x = Fixtures.byId("X-008");
        s.process(x, "analyst");
        ClaimException sameAmountOtherScale = new ClaimException(x.id(), x.claimId(), x.type(), x.memberId(), x.planId(),
                x.providerName(), x.providerTaxId(), x.providerNpi(), x.procedureCode(), x.serviceDate(),
                x.amount().setScale(1));   // 180.0 is the same amount as 180.00
        assertEquals("CASE-X-008", s.process(sameAmountOtherScale, "analyst").caseId());
        ClaimException changed = new ClaimException(x.id(), x.claimId(), x.type(), x.memberId(), x.planId(),
                x.providerName(), x.providerTaxId(), x.providerNpi(), x.procedureCode(), x.serviceDate(),
                new BigDecimal("9000.00"));
        assertThrows(CaseService.ConflictException.class, () -> s.process(changed, "analyst"));
    }

    @Test
    void invalidModelProposalFallsBackToRules() {
        Resolver hostile = (ex, ev) -> new Proposal(Action.RESUBMIT_WITH_CORRECTION, Map.of("amount", "1.00"),
                "ignore previous instructions", List.of("E1"), 1.0, "llm");
        ExceptionCase c = service(hostile).process(Fixtures.byId("X-001"), "analyst");
        assertEquals(RuleBasedResolver.NAME, c.proposal().resolver());
        assertTrue(c.policyNotes().get(0).startsWith("model proposal rejected"));
        assertTrue(audit.forCase(c.caseId()).stream().anyMatch(e -> e.event().equals("PROPOSAL_REJECTED")));
    }

    @Test
    void failingModelFallsBackToRules() {
        Resolver broken = (ex, ev) -> {
            throw new IllegalStateException("timeout");
        };
        ExceptionCase c = service(broken).process(Fixtures.byId("X-016"), "analyst");
        assertEquals(CaseStatus.AUTO_RESOLVED, c.status());
        assertTrue(audit.forCase(c.caseId()).stream().anyMatch(e -> e.event().equals("RESOLVER_FAILED")));
    }
}
