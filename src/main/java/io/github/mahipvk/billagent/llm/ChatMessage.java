package io.github.mahipvk.billagent.llm;

import java.util.List;

/** Provider-neutral conversation message so the agent loop can be unit tested without AWS. */
public record ChatMessage(Role role, List<Part> parts) {

    public enum Role { USER, ASSISTANT }

    public sealed interface Part permits Text, ToolCall, ToolResult {}

    public record Text(String text) implements Part {}

    /** inputJson is the tool input as a JSON object string. */
    public record ToolCall(String id, String name, String inputJson) implements Part {}

    public record ToolResult(String toolCallId, String json, boolean error) implements Part {}

    public static ChatMessage user(String text) {
        return new ChatMessage(Role.USER, List.of(new Text(text)));
    }
}
