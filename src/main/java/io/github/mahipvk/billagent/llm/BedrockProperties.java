package io.github.mahipvk.billagent.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bedrock settings. Model ids are cross-region inference profile ids so traffic can spread
 * across regions instead of throttling. Guardrail id/version come from the CloudFormation stack outputs.
 */
@ConfigurationProperties(prefix = "bedrock")
public record BedrockProperties(
        String region,
        String fastModelId,
        String smartModelId,
        String guardrailId,
        String guardrailVersion,
        int maxTokens) {
}
