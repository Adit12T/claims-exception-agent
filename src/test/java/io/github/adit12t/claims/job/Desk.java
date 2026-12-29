package io.github.adit12t.claims.job;

import io.github.adit12t.claims.Fixtures;
import io.github.adit12t.claims.audit.AuditEntry;
import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.intake.ClaimTriage;
import io.github.adit12t.claims.intake.IntakeService;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import io.github.adit12t.claims.service.CaseRepository;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.Ledger;
import io.github.adit12t.claims.store.JdbcAuditLog;
import io.github.adit12t.claims.store.JdbcCaseRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** The real services on a real (H2) database. A second Desk on the same database is the application after a restart. */
final class Desk {

    static final String FILE = sample();

    final DriverManagerDataSource source;
    final JdbcClient jdbc;
    final CaseRepository cases;
    final AuditLog audit;
    final Ledger ledger;
    final CaseService service;
    final IntakeService intake;
    final IntakeJobStore jobs;
    final IntakeSteps steps;

    Desk() {
        this(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
    }

    private Desk(DriverManagerDataSource source) {
        this.source = source;
        Clock clock = Clock.systemUTC();
        JsonMapper json = JsonMapper.builder().build();
        jdbc = JdbcClient.create(source);
        cases = new JdbcCaseRepository(jdbc, json);
        audit = new JdbcAuditLog(jdbc, clock);
        ledger = new Ledger(new TransactionTemplate(new DataSourceTransactionManager(source)));
        service = new CaseService(Fixtures.reference(), new RuleBasedResolver(), new ResolutionPolicy(0.8), cases, audit,
                clock, new SimpleMeterRegistry(), ledger);
        intake = new IntakeService(new ClaimTriage(Fixtures.reference()), service, audit, ledger);
        jobs = new IntakeJobStore(jdbc, json);
        steps = new IntakeSteps(intake, jobs, audit, ledger, clock);
    }

    Desk restarted() {
        return new Desk(source);
    }

    String submit() {
        jobs.insert("INTAKE-test", "analyst", FILE, intake.countClaims(FILE), Clock.systemUTC().instant());
        return "INTAKE-test";
    }

    /** What happened, without the times: the same list means the same effects. */
    List<String> events() {
        return audit.all().stream().map(e -> e.caseId() + " " + e.event() + " " + e.detail()).toList();
    }

    List<AuditEntry> entries() {
        return audit.all();
    }

    /** The sample file with its claims repeated under other ids, so that the job needs several batches. */
    private static String sample() {
        try {
            String text = Files.readString(Path.of("src/main/resources/static/samples/northgate-837.x12"));
            int first = text.indexOf("NM1*85");
            int end = text.indexOf("SE*");
            StringBuilder out = new StringBuilder(text.substring(0, first));
            for (int i = 0; i < 4; i++) {
                out.append(text.substring(first, end).replace("N-0", "R" + i + "-0"));
            }
            return out.append(text.substring(end)).toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
