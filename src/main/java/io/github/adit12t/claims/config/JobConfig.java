package io.github.adit12t.claims.config;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.intake.IntakeService;
import io.github.adit12t.claims.job.IntakeJobStore;
import io.github.adit12t.claims.job.IntakeJobs;
import io.github.adit12t.claims.job.IntakeRunner;
import io.github.adit12t.claims.job.IntakeSteps;
import io.github.adit12t.claims.job.LocalIntakeRunner;
import io.github.adit12t.claims.job.TemporalIntakeRunner;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.Ledger;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.WorkerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Background work: intake jobs that survive a restart, and the limit on how long an approval may wait. */
@Configuration
@EnableScheduling
public class JobConfig {

    @Bean
    IntakeJobStore intakeJobStore(JdbcClient jdbc, JsonMapper json) {
        return new IntakeJobStore(jdbc, json);
    }

    @Bean
    IntakeSteps intakeSteps(IntakeService intake, IntakeJobStore jobs, AuditLog audit, Ledger ledger, Clock clock) {
        return new IntakeSteps(intake, jobs, audit, ledger, clock);
    }

    @Bean
    IntakeJobs intakeJobs(IntakeService intake, IntakeJobStore jobs, IntakeRunner runner, Clock clock) {
        return new IntakeJobs(intake, jobs, runner, clock);
    }

    @Bean
    Sweeper sweeper(IntakeJobs jobs, CaseService cases, Clock clock, @Value("${claims.approval-limit}") Duration limit) {
        return new Sweeper(jobs, cases, clock, limit);
    }

    /** Both checks read the state from the database, so nothing is lost while the application is down. */
    static class Sweeper {

        private final IntakeJobs jobs;
        private final CaseService cases;
        private final Clock clock;
        private final Duration limit;

        Sweeper(IntakeJobs jobs, CaseService cases, Clock clock, Duration limit) {
            this.jobs = jobs;
            this.cases = cases;
            this.clock = clock;
            this.limit = limit;
        }

        @Scheduled(initialDelayString = "PT1S", fixedDelayString = "${claims.sweep-interval}")
        void resumeJobs() {
            jobs.resume();
        }

        @Scheduled(initialDelayString = "PT1S", fixedDelayString = "${claims.sweep-interval}")
        void escalateOverdueApprovals() {
            if (limit.isPositive()) {
                cases.escalateOverdue(clock.instant().minus(limit));
            }
        }
    }

    @Configuration
    @ConditionalOnProperty(name = "claims.intake.runner", havingValue = "local", matchIfMissing = true)
    static class LocalRunner {

        /** One thread: cases are processed one at a time anyway. */
        @Bean(destroyMethod = "shutdownNow")
        ExecutorService intakeExecutor() {
            return Executors.newSingleThreadExecutor(Thread.ofPlatform().name("intake-job").daemon().factory());
        }

        @Bean
        IntakeRunner intakeRunner(IntakeSteps steps, IntakeJobStore jobs, ExecutorService intakeExecutor) {
            return new LocalIntakeRunner(steps, jobs, intakeExecutor);
        }
    }

    @Configuration
    @ConditionalOnProperty(name = "claims.intake.runner", havingValue = "temporal")
    static class TemporalRunner {

        @Bean(destroyMethod = "shutdownNow")
        WorkflowServiceStubs temporalService(@Value("${claims.temporal.target}") String target) {
            return WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder().setTarget(target).build());
        }

        @Bean
        WorkflowClient temporalClient(WorkflowServiceStubs service, @Value("${claims.temporal.namespace}") String namespace) {
            return WorkflowClient.newInstance(service, WorkflowClientOptions.newBuilder().setNamespace(namespace).build());
        }

        @Bean(initMethod = "start", destroyMethod = "shutdownNow")
        WorkerFactory temporalWorkers(WorkflowClient client, IntakeSteps steps) {
            WorkerFactory factory = WorkerFactory.newInstance(client);
            TemporalIntakeRunner.register(factory, steps);
            return factory;
        }

        @Bean
        IntakeRunner intakeRunner(WorkflowClient client) {
            return new TemporalIntakeRunner(client);
        }
    }
}
