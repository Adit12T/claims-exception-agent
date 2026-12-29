package io.github.adit12t.claims.config;

import io.github.adit12t.claims.audit.AuditLog;
import io.github.adit12t.claims.intake.ClaimTriage;
import io.github.adit12t.claims.intake.IntakeService;
import io.micrometer.core.instrument.MeterRegistry;
import io.github.adit12t.claims.policy.ResolutionPolicy;
import io.github.adit12t.claims.resolve.LlmResolver;
import io.github.adit12t.claims.resolve.ReferenceData;
import io.github.adit12t.claims.resolve.Resolver;
import io.github.adit12t.claims.resolve.RuleBasedResolver;
import io.github.adit12t.claims.service.CaseRepository;
import io.github.adit12t.claims.service.CaseService;
import io.github.adit12t.claims.service.Ledger;
import io.github.adit12t.claims.store.JdbcAuditLog;
import io.github.adit12t.claims.store.JdbcCaseRepository;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;

@Configuration
public class AgentConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ReferenceData referenceData(@Value("${claims.auto-limit}") BigDecimal autoLimit) {
        return ReferenceData.load(autoLimit);
    }

    @Bean
    ResolutionPolicy resolutionPolicy(@Value("${claims.min-confidence}") double minConfidence) {
        return new ResolutionPolicy(minConfidence);
    }

    /** The model resolver when a chat model is configured (CHAT_MODEL=openai), otherwise the rules. */
    @Bean
    Resolver resolver(ObjectProvider<ChatModel> chatModel) {
        ChatModel model = chatModel.getIfAvailable();
        return model == null ? new RuleBasedResolver() : new LlmResolver(ChatClient.create(model));
    }

    @Bean
    CaseRepository caseRepository(JdbcClient jdbc, JsonMapper json) {
        return new JdbcCaseRepository(jdbc, json);
    }

    @Bean
    AuditLog auditLog(JdbcClient jdbc, Clock clock) {
        return new JdbcAuditLog(jdbc, clock);
    }

    @Bean
    Ledger ledger(PlatformTransactionManager transactions) {
        return new Ledger(new TransactionTemplate(transactions));
    }

    @Bean
    CaseService caseService(ReferenceData reference, Resolver resolver, ResolutionPolicy policy, CaseRepository cases,
                            AuditLog audit, Clock clock, MeterRegistry meters, Ledger ledger) {
        return new CaseService(reference, resolver, policy, cases, audit, clock, meters, ledger);
    }

    @Bean
    IntakeService intakeService(ReferenceData reference, CaseService cases, AuditLog audit, Ledger ledger) {
        return new IntakeService(new ClaimTriage(reference), cases, audit, ledger);
    }
}
