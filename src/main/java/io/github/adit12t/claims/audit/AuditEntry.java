package io.github.adit12t.claims.audit;

import java.time.Instant;

/** One audit event. {@code hash} covers this entry and the previous entry's hash, so edits are detectable. */
public record AuditEntry(long seq, String caseId, String event, String actor, String detail, Instant at,
                         String prevHash, String hash) {}
