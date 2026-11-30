package io.github.mahipvk.billagent.llm;

import java.util.List;

public interface LlmClient {
    LlmReply chat(String modelId, String systemPrompt, List<ChatMessage> messages, List<ToolDefinition> tools);
}
