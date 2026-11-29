package io.github.adit12t.claims.store;

import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.AuditEntry;
import io.github.adit12t.claims.audit.AuditLog;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Audit log table. The application only inserts; the sequence number is the primary key, so two writers can
 * never fork the chain. Times are stored as ISO text so the hash input is byte-for-byte the same when read back.
 */
public class JdbcAuditLog implements AuditLog {

    private static final int MAX_DETAIL = 4000;
    private static final String COLUMNS = "seq, case_id, event, actor, detail, occurred_at, prev_hash, hash";

    private final JdbcClient jdbc;
    private final Clock clock;

    public JdbcAuditLog(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public synchronized AuditEntry append(String caseId, String event, String actor, String detail) {
        var last = jdbc.sql("select seq, hash from audit_log order by seq desc limit 1")
                .query((rs, n) -> new Object[]{rs.getLong(1), rs.getString(2)}).optional();
        long seq = last.map(r -> (Long) r[0] + 1).orElse(1L);
        String prev = last.map(r -> (String) r[1]).orElse(AuditChain.GENESIS);
        // Clip before hashing, so the stored row and its hash agree.
        String clipped = detail.length() > MAX_DETAIL ? detail.substring(0, MAX_DETAIL) : detail;
        AuditEntry e = AuditChain.link(seq, caseId, event, actor, clipped, clock.instant(), prev);
        jdbc.sql("insert into audit_log (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(e.seq(), e.caseId(), e.event(), e.actor(), e.detail(), e.at().toString(), e.prevHash(), e.hash())
                .update();
        return e;
    }

    @Override
    public List<AuditEntry> all() {
        return jdbc.sql("select " + COLUMNS + " from audit_log order by seq").query(this::row).list();
    }

    @Override
    public List<AuditEntry> forCase(String caseId) {
        return jdbc.sql("select " + COLUMNS + " from audit_log where case_id = ? order by seq").param(caseId)
                .query(this::row).list();
    }

    private AuditEntry row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new AuditEntry(rs.getLong("seq"), rs.getString("case_id"), rs.getString("event"), rs.getString("actor"),
                rs.getString("detail"), Instant.parse(rs.getString("occurred_at")), rs.getString("prev_hash"), rs.getString("hash"));
    }
}
