package com.supportflow.aigateway;

import com.supportflow.tenancy.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * The only way modules talk to a model. Which model is Spring AI configuration (AI-8);
 * this adds what every call needs: the tenant's monthly budget, and usage metering (AI-6).
 * Call it inside TenantContext.callAs and outside a transaction: a slow model call must not hold a DB connection.
 */
@Service
public class AiGateway {

    private static final Logger log = LoggerFactory.getLogger(AiGateway.class);

    public record UsageLine(String feature, String model, long calls, long inputTokens, long outputTokens, BigDecimal costUsd) {
    }

    public record MonthUsage(LocalDate month, long tokenBudget, long tokensUsed, BigDecimal costUsd, List<UsageLine> lines) {
    }

    private final ObjectProvider<ChatModel> chatModels;
    private final AiUsageRepository usage;
    private final AiProperties props;

    AiGateway(ObjectProvider<ChatModel> chatModels, AiUsageRepository usage, AiProperties props) {
        this.chatModels = chatModels;
        this.usage = usage;
        this.props = props;
    }

    /**
     * Asks the model and maps the answer onto {@code type} (Spring AI adds the JSON-schema instructions).
     * Empty when AI is switched off (no provider configured) or the tenant's budget is spent.
     * Provider errors propagate, so an outbox listener is retried later.
     */
    public <T> Optional<T> ask(String feature, String system, String user, Class<T> type) {
        ChatModel model = chatModels.getIfAvailable();
        if (model == null) {
            return Optional.empty();
        }
        if (usage.tokensSince(monthStart()) >= props.monthlyTokenBudget()) {
            log.info("AI budget spent for tenant {}; skipping {}", TenantContext.current().orElse(null), feature);
            return Optional.empty();
        }
        var answer = ChatClient.create(model).prompt().system(system).user(user).call().responseEntity(type);
        var response = answer.response();
        if (response != null) {
            Usage tokens = response.getMetadata().getUsage();
            usage.save(new AiUsage(feature, response.getMetadata().getModel(),
                    nullToZero(tokens.getPromptTokens()), nullToZero(tokens.getCompletionTokens())));
        }
        return Optional.ofNullable(answer.entity());
    }

    /** Meters a call another service made (e.g. AI Intelligence reports its tokens in its events). Call inside TenantContext. */
    @Transactional
    public void recordUsage(String feature, String model, long inputTokens, long outputTokens) {
        usage.save(new AiUsage(feature, model, inputTokens, outputTokens));
    }

    @Transactional(readOnly = true)
    public MonthUsage thisMonth() {
        List<UsageLine> lines = usage.totalsSince(monthStart()).stream()
                .map(t -> new UsageLine(t.feature(), t.model(), t.calls(), t.inputTokens(), t.outputTokens(),
                        cost(t.inputTokens(), t.outputTokens())))
                .toList();
        long used = lines.stream().mapToLong(l -> l.inputTokens() + l.outputTokens()).sum();
        BigDecimal cost = lines.stream().map(UsageLine::costUsd).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new MonthUsage(LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1), props.monthlyTokenBudget(), used, cost, lines);
    }

    private BigDecimal cost(long input, long output) {
        return props.inputPricePerMillion().multiply(BigDecimal.valueOf(input))
                .add(props.outputPricePerMillion().multiply(BigDecimal.valueOf(output)))
                .divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
    }

    private static long nullToZero(Integer value) {
        return value == null ? 0 : value;
    }

    // ponytail: calendar month in UTC; per-tenant billing day when plans exist
    private static Instant monthStart() {
        return LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC);
    }
}
