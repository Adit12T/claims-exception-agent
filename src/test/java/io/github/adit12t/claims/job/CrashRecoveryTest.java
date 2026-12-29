package io.github.adit12t.claims.job;

import io.github.adit12t.claims.Fixtures;
import io.github.adit12t.claims.audit.AuditChain;
import io.github.adit12t.claims.audit.AuditEntry;
import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.domain.CaseStatus;
import io.github.adit12t.claims.domain.ExceptionCase;
import io.github.adit12t.claims.intake.ClaimTriage;
import io.github.adit12t.claims.intake.IntakeService;
import io.github.adit12t.claims.job.IntakeJob.State;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.CaseService.DecisionError;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kills the work at many points and checks that the result is the same as for a run with no crash. */
class CrashRecoveryTest {

    /** Stands for the death of the process: an Error, so no handler in the code under test may absorb it. */
    private static final class Crash extends Error {
        private static final long serialVersionUID = 1L;
    }

    private static List<String> withoutCrash() {
        Desk d = new Desk();
        String id = d.submit();
        while (d.steps.nextBatch(id, () -> { })) {
            // next
        }
        d.steps.finish(id);
        return d.events();
    }

    @Test
    void aCrashAfterAnyClaimLosesNothingAndRepeatsNothing() {
        List<String> expected = withoutCrash();
        assertEquals(1, expected.stream().filter(e -> e.contains("X12_INGESTED")).count());
        for (int crashAt = 1; crashAt <= 40; crashAt += 3) {
            Desk d = new Desk();
            String id = d.submit();
            AtomicInteger claims = new AtomicInteger();
            int at = crashAt;
            assertThrows(Crash.class, () -> {
                while (d.steps.nextBatch(id, () -> {
                    if (claims.incrementAndGet() == at) {
                        throw new Crash();
                    }
                })) {
                    // next
                }
            });
            Desk after = d.restarted();
            new LocalIntakeRunner(after.steps, after.jobs, Runnable::run).start(id);
            assertEquals(expected, after.events(), "crash after claim " + crashAt);
            assertTrue(AuditChain.firstBreak(after.entries()).isEmpty());
            assertEquals(State.DONE, after.jobs.find(id).orElseThrow().state());
        }
    }

    @Test
    void aCaseIsNeverStoredWithoutItsAuditEntries() {
        for (int failAt = 1; failAt <= 3; failAt++) {
            Desk d = new Desk();
            AtomicInteger appends = new AtomicInteger();
            int at = failAt;
            CaseService dying = service(d, new RuleBasedResolver(), new DyingLog(d.audit, () -> appends.incrementAndGet() == at));
            assertThrows(Crash.class, () -> dying.process(Fixtures.byId("X-001"), "analyst"));
            assertTrue(d.cases.find("CASE-X-001").isEmpty() && d.entries().isEmpty(), "failure at entry " + failAt);
            assertEquals(CaseStatus.AUTO_RESOLVED, d.service.process(Fixtures.byId("X-001"), "analyst").status());
        }
        Desk d = new Desk();
        ExceptionCase c = d.service.process(Fixtures.byId("X-003"), "analyst");
        assertThrows(Crash.class, () -> service(d, new RuleBasedResolver(), new DyingLog(d.audit, () -> true)).approve(c.caseId(), "approver", "ok"));
        assertEquals(CaseStatus.PENDING_APPROVAL, d.cases.find(c.caseId()).orElseThrow().status());
    }

    @Test
    void aJobThatKillsTheProcessEveryTimeIsStopped() {
        Desk d = new Desk();
        String id = d.submit();
        for (int i = 0; i < LocalIntakeRunner.MAX_ATTEMPTS; i++) {
            d.jobs.countAttempt(id);
        }
        new LocalIntakeRunner(d.steps, d.jobs, Runnable::run).start(id);
        IntakeJob job = d.jobs.find(id).orElseThrow();
        assertEquals(State.FAILED, job.state());
        assertEquals(1, d.events().stream().filter(e -> e.contains("INTAKE_FAILED")).count());
        assertNull(d.jdbc.sql("select body from intake_job").query(String.class).optional().orElse(null));
    }

    @Test
    void manyRestartsAreFineWhileTheJobMovesOn() {
        Desk d = new Desk();
        String id = d.submit();
        for (int restart = 0; restart < 3; restart++) {
            for (int i = 0; i < LocalIntakeRunner.MAX_ATTEMPTS - 1; i++) {
                d.jobs.countAttempt(id);
            }
            assertTrue(d.steps.nextBatch(id, () -> { }));
        }
        new LocalIntakeRunner(d.steps, d.jobs, Runnable::run).start(id);
        assertEquals(State.DONE, d.jobs.find(id).orElseThrow().state());
    }

    @Test
    void theFileTextIsRemovedWhenTheJobEnds() {
        Desk d = new Desk();
        String id = d.submit();
        new LocalIntakeRunner(d.steps, d.jobs, Runnable::run).start(id);
        assertEquals(1, d.jdbc.sql("select count(*) from intake_job where body is null").query(Integer.class).single());
        assertEquals(40, d.jobs.find(id).orElseThrow().report().claimsRead());
    }

    /**
     * The first worker hangs in a model call in the second batch. Temporal misses its heartbeat and gives the step to
     * the second worker, which ends the job. Then the first one wakes up and goes on: it must change nothing.
     */
    @Test
    void temporalReplacesAStuckWorkerAndTheStuckOneDoesNoHarmLater() throws Exception {
        List<String> expected = withoutCrash();
        Desk d = new Desk();
        String id = d.submit();
        CountDownLatch stuck = new CountDownLatch(1);
        CountDownLatch wake = new CountDownLatch(1);
        CountDownLatch woke = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Resolver hanging = (ex, evidence) -> {
            if (calls.incrementAndGet() == 12) {
                stuck.countDown();
                try {
                    wake.await();
                } catch (InterruptedException e) {
                    throw new Crash();
                } finally {
                    woke.countDown();
                }
            }
            return new RuleBasedResolver().propose(ex, evidence);
        };
        try (TestWorkflowEnvironment env = TestWorkflowEnvironment.newInstance()) {
            Duration heartbeat = Duration.ofSeconds(2);
            WorkflowClient client = env.getWorkflowClient();
            CaseService slowService = service(d, hanging, d.audit);
            IntakeService slowIntake = new IntakeService(new ClaimTriage(Fixtures.reference()), slowService, d.audit, d.ledger);
            WorkerFactory first = WorkerFactory.newInstance(client);
            TemporalIntakeRunner.register(first, new IntakeSteps(slowIntake, d.jobs, d.audit, d.ledger, Clock.systemUTC()), heartbeat);
            first.start();
            TemporalIntakeRunner runner = new TemporalIntakeRunner(client);
            runner.start(id);
            runner.start(id);   // the sweep finds the same job again: no second workflow
            assertTrue(stuck.await(30, TimeUnit.SECONDS));

            Desk other = d.restarted();
            WorkerFactory second = WorkerFactory.newInstance(client);
            TemporalIntakeRunner.register(second, other.steps, heartbeat);
            second.start();
            WorkflowStub.fromTyped(client.newWorkflowStub(IntakeWorkflow.class, id)).getResult(60, TimeUnit.SECONDS, Void.class);
            assertEquals(expected, other.events());

            wake.countDown();
            assertTrue(woke.await(10, TimeUnit.SECONDS));
            first.shutdown();
            first.awaitTermination(20, TimeUnit.SECONDS);
            assertEquals(expected, other.events(), "the late worker changed something");
            assertTrue(AuditChain.firstBreak(other.entries()).isEmpty());
            assertEquals(State.DONE, other.jobs.find(id).orElseThrow().state());
            String history = client.fetchHistory(id).getHistory().toString();
            assertTrue(history.contains(id) && !history.contains("LAKESIDE") && !history.contains("M1001"),
                    "no claim data in Temporal");
            second.shutdownNow();
        }
    }

    @Test
    void aSlowWorkerDoesNotOverwriteACaseThatAnotherOneFinished() {
        Desk d = new Desk();
        Desk other = d.restarted();
        Resolver slow = (ex, evidence) -> {
            ExceptionCase done = other.service.process(ex, "analyst");
            assertNull(other.service.approve(done.caseId(), "approver", "confirmed").error());
            return new RuleBasedResolver().propose(ex, evidence);
        };
        ExceptionCase seen = service(d, slow, d.audit).process(Fixtures.byId("X-003"), "analyst");
        assertEquals(CaseStatus.APPROVED, seen.status());
        assertEquals(4, d.entries().size());   // CASE_CREATED, PROPOSED, ROUTED, APPROVED: once each
    }

    @Test
    void anOverdueApprovalGoesToAnAdjusterOnce() {
        Desk d = new Desk();
        ExceptionCase c = d.service.process(Fixtures.byId("X-003"), "analyst");
        assertEquals(0, d.service.escalateOverdue(c.createdAt()));
        Instant later = c.createdAt().plus(Duration.ofSeconds(1));
        assertEquals(1, d.service.escalateOverdue(later));
        assertEquals(0, d.service.escalateOverdue(later));
        ExceptionCase stored = d.cases.find(c.caseId()).orElseThrow();
        assertEquals(CaseStatus.ESCALATED, stored.status());
        assertEquals(DecisionError.NOT_PENDING, d.service.approve(c.caseId(), "approver", "late").error());
        assertEquals(1, d.events().stream().filter(e -> e.contains("APPROVAL_OVERDUE")).count());
    }

    private static CaseService service(Desk d, Resolver resolver, AuditLog log) {
        return new CaseService(Fixtures.reference(), resolver, new ResolutionPolicy(0.8), d.cases, log,
                Clock.systemUTC(), new SimpleMeterRegistry(), d.ledger);
    }

    /** Passes entries on until {@code dieNow} says so. */
    private record DyingLog(AuditLog target, java.util.function.BooleanSupplier dieNow) implements AuditLog {

        @Override
        public AuditEntry append(String caseId, String event, String actor, String detail) {
            if (dieNow.getAsBoolean()) {
                throw new Crash();
            }
            return target.append(caseId, event, actor, detail);
        }

        @Override
        public List<AuditEntry> all() {
            return target.all();
        }

        @Override
        public List<AuditEntry> forCase(String caseId) {
            return target.forCase(caseId);
        }
    }
}
