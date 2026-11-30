package io.github.mahipvk.billagent.llm;

import java.util.List;

public record LlmReply(
        List<ChatMessage.Part> parts,
        StopReason stopReason,
        int inputTokens,
        int outputTokens,
        String modelId) {

    public enum StopReason { END_TURN, TOOL_USE, GUARDRAIL_INTERVENED, MAX_TOKENS, OTHER }
}
