package com.supportflow.aigateway;

import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * {@code supportflow.ai.*}. The provider itself is Spring AI's configuration (spring.ai.*);
 * these are SupportFlow's own limits and the prices used for cost estimates (AI-6).
 */
@Validated
@ConfigurationProperties("supportflow.ai")
public record AiProperties(
        @DefaultValue("2000000") @PositiveOrZero long monthlyTokenBudget,
        /** USD per 1M tokens. Defaults: Groq openai/gpt-oss-20b. */
        @DefaultValue("0.17") BigDecimal inputPricePerMillion,
        @DefaultValue("0.36") BigDecimal outputPricePerMillion) {
}
