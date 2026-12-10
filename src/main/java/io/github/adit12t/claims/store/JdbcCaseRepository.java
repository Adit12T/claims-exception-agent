package io.github.adit12t.claims.store;

import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.service.CaseRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Cases as JSON documents, keyed by case id, with the status in its own column for the approval queue. */
public class JdbcCaseRepository implements CaseRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcCaseRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(ExceptionCase c) {
        String body = json.writeValueAsString(c);
        int updated = jdbc.sql("update exception_case set status = ?, body = ? where case_id = ?")
                .params(c.status().name(), body, c.caseId()).update();
        if (updated == 0) {
            jdbc.sql("insert into exception_case (case_id, status, created_at, body) values (?, ?, ?, ?)")
                    .params(c.caseId(), c.status().name(), c.createdAt().toString(), body).update();
        }
    }

    @Override
    public Optional<ExceptionCase> find(String caseId) {
        return jdbc.sql("select body from exception_case where case_id = ?").param(caseId)
                .query(String.class).optional().map(this::read);
    }

    @Override
    public List<ExceptionCase> findByStatus(CaseStatus status) {
        return jdbc.sql("select body from exception_case where status = ? order by created_at, case_id")
                .param(status.name()).query(String.class).list().stream().map(this::read).toList();
    }

    @Override
    public List<ExceptionCase> recent(int limit) {
        return jdbc.sql("select body from exception_case order by created_at desc, case_id limit ?").param(limit)
                .query(String.class).list().stream().map(this::read).toList();
    }

    @Override
    public Map<CaseStatus, Long> countByStatus() {
        Map<CaseStatus, Long> counts = new EnumMap<>(CaseStatus.class);
        jdbc.sql("select status, count(*) from exception_case group by status")
                .query((rs, n) -> counts.put(CaseStatus.valueOf(rs.getString(1)), rs.getLong(2))).list();
        return counts;
    }

    private ExceptionCase read(String body) {
        return json.readValue(body, ExceptionCase.class);
    }
}
