package io.github.adit12t.claims.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Hash chain over the audit log: each entry's SHA-256 covers its own fields and the previous hash.
 * Changing, removing or reordering any entry breaks every hash after it, and {@link #firstBreak} finds where.
 */
public final class AuditChain {

    public static final String GENESIS = "0".repeat(64);

    private AuditChain() {}

    public static AuditEntry link(long seq, String caseId, String event, String actor, String detail, Instant at,
                                  String prevHash) {
        return new AuditEntry(seq, caseId, event, actor, detail, at, prevHash,
                hash(seq, caseId, event, actor, detail, at, prevHash));
    }

    /** The sequence number of the first entry that does not verify, or empty if the whole chain is intact. */
    public static Optional<Long> firstBreak(List<AuditEntry> entries) {
        String prev = GENESIS;
        long expectedSeq = 1;
        for (AuditEntry e : entries) {
            if (e.seq() != expectedSeq || !e.prevHash().equals(prev)
                    || !e.hash().equals(hash(e.seq(), e.caseId(), e.event(), e.actor(), e.detail(), e.at(), e.prevHash()))) {
                return Optional.of(e.seq());
            }
            prev = e.hash();
            expectedSeq++;
        }
        return Optional.empty();
    }

    static String hash(long seq, String caseId, String event, String actor, String detail, Instant at, String prev) {
        // Length-prefixed fields: no separator inside a value can make two different entries hash the same.
        StringBuilder canonical = new StringBuilder();
        for (String field : new String[]{Long.toString(seq), caseId, event, actor, detail, at.toString(), prev}) {
            String value = field == null ? "" : field;
            canonical.append(value.length()).append(':').append(value).append(';');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required", e);
        }
    }
}
