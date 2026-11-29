package io.github.adit12t.claims.audit;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** Audit log for tests and the offline evaluation. */
public class InMemoryAuditLog implements AuditLog {

    private final List<AuditEntry> entries = new ArrayList<>();
    private final Clock clock;

    public InMemoryAuditLog(Clock clock) {
        this.clock = clock;
    }

    @Override
    public synchronized AuditEntry append(String caseId, String event, String actor, String detail) {
        String prev = entries.isEmpty() ? AuditChain.GENESIS : entries.get(entries.size() - 1).hash();
        AuditEntry entry = AuditChain.link(entries.size() + 1, caseId, event, actor, detail, clock.instant(), prev);
        entries.add(entry);
        return entry;
    }

    @Override
    public synchronized List<AuditEntry> all() {
        return List.copyOf(entries);
    }

    @Override
    public synchronized List<AuditEntry> forCase(String caseId) {
        return entries.stream().filter(e -> e.caseId().equals(caseId)).toList();
    }

    /** Test hook: replace an entry as an attacker with database access could. */
    synchronized void tamper(int index, AuditEntry replacement) {
        entries.set(index, replacement);
    }
}
