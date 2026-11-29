package io.github.adit12t.claims.audit;

import java.util.List;

/** Append-only audit log. Implementations: {@link InMemoryAuditLog}, {@code store.JdbcAuditLog}. */
public interface AuditLog {

    AuditEntry append(String caseId, String event, String actor, String detail);

    List<AuditEntry> all();

    List<AuditEntry> forCase(String caseId);
}
