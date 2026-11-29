package io.github.adit12t.claims.audit;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditChainTest {

    private InMemoryAuditLog log() {
        InMemoryAuditLog log = new InMemoryAuditLog(Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC));
        log.append("C1", "CASE_CREATED", "analyst", "a");
        log.append("C1", "PROPOSED", "rule-based", "b");
        log.append("C1", "APPROVED", "approver", "c");
        return log;
    }

    @Test
    void intactChainVerifies() {
        assertTrue(AuditChain.firstBreak(log().all()).isEmpty());
    }

    @Test
    void editedEntryIsFound() {
        InMemoryAuditLog log = log();
        AuditEntry e = log.all().get(1);
        log.tamper(1, new AuditEntry(e.seq(), e.caseId(), e.event(), "someone-else", e.detail(), e.at(), e.prevHash(),
                e.hash()));
        assertEquals(Optional.of(2L), AuditChain.firstBreak(log.all()));
    }

    @Test
    void rehashedEditStillBreaksTheNextEntry() {
        InMemoryAuditLog log = log();
        AuditEntry e = log.all().get(1);
        log.tamper(1, AuditChain.link(e.seq(), e.caseId(), "REJECTED", e.actor(), e.detail(), e.at(), e.prevHash()));
        assertEquals(Optional.of(3L), AuditChain.firstBreak(log.all()));
    }

    @Test
    void separatorsInsideValuesCannotCollide() {
        Instant at = Instant.EPOCH;
        assertTrue(!AuditChain.hash(1, "a;b", "c", "d", "e", at, "p").equals(AuditChain.hash(1, "a", "b;c", "d", "e", at, "p")));
    }
}
