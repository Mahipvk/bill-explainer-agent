package io.github.mahipvk.billagent.agent;

import java.util.List;

public record AgentResult(
        String answer,
        String modelTier,
        String modelId,
        List<ToolStep> steps,
        boolean grounded,
        List<String> ungroundedAmounts,
        boolean guardrailIntervened,
        int inputTokens,
        int outputTokens,
        long latencyMs) {

    public record ToolStep(String tool, String input, String output, boolean error) {
    }
}
