package io.github.mahipvk.billagent.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.GuardrailConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.InferenceConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.Tool;
import software.amazon.awssdk.services.bedrockruntime.model.ToolConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.ToolInputSchema;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultStatus;
import software.amazon.awssdk.services.bedrockruntime.model.ToolSpecification;
import software.amazon.awssdk.services.bedrockruntime.model.ToolUseBlock;

import java.util.ArrayList;
import java.util.List;

/**
 * Amazon Bedrock Converse API client: one request shape for every model, native tool use,
 * and a Bedrock Guardrail applied to both the user input and the model output.
 * Credentials come from the default AWS provider chain (aws configure / SSO / instance role).
 */
@Component
@ConditionalOnProperty(name = "llm.provider", havingValue = "bedrock", matchIfMissing = true)
public class BedrockConverseClient implements LlmClient {

    private final BedrockRuntimeClient client;
    private final BedrockProperties props;

    public BedrockConverseClient(BedrockProperties props) {
        this.props = props;
        this.client = BedrockRuntimeClient.builder().region(Region.of(props.region())).build();
    }

    @Override
    public LlmReply chat(String modelId, String systemPrompt, List<ChatMessage> messages, List<ToolDefinition> tools) {
        ConverseRequest.Builder request = ConverseRequest.builder()
                .modelId(modelId)
                .system(SystemContentBlock.builder().text(systemPrompt).build())
                .messages(messages.stream().map(BedrockConverseClient::toBedrock).toList())
                .inferenceConfig(InferenceConfiguration.builder().temperature(0f).maxTokens(props.maxTokens()).build());

        if (!tools.isEmpty()) {
            request.toolConfig(ToolConfiguration.builder().tools(tools.stream().map(BedrockConverseClient::toTool).toList()).build());
        }
        if (props.guardrailId() != null && !props.guardrailId().isBlank()) {
            request.guardrailConfig(GuardrailConfiguration.builder()
                    .guardrailIdentifier(props.guardrailId())
                    .guardrailVersion(props.guardrailVersion())
                    .build());
        }

        ConverseResponse response = client.converse(request.build());
        List<ChatMessage.Part> parts = new ArrayList<>();
        for (ContentBlock block : response.output().message().content()) {
            if (block.text() != null) {
                parts.add(new ChatMessage.Text(block.text()));
            } else if (block.toolUse() != null) {
                ToolUseBlock use = block.toolUse();
                parts.add(new ChatMessage.ToolCall(use.toolUseId(), use.name(), DocumentJson.toJson(use.input())));
            }
        }
        return new LlmReply(parts, map(response.stopReason()),
                response.usage().inputTokens(), response.usage().outputTokens(), modelId);
    }

    private static LlmReply.StopReason map(StopReason reason) {
        if (reason == null) {
            return LlmReply.StopReason.OTHER;
        }
        return switch (reason) {
            case END_TURN, STOP_SEQUENCE -> LlmReply.StopReason.END_TURN;
            case TOOL_USE -> LlmReply.StopReason.TOOL_USE;
            case GUARDRAIL_INTERVENED, CONTENT_FILTERED -> LlmReply.StopReason.GUARDRAIL_INTERVENED;
            case MAX_TOKENS -> LlmReply.StopReason.MAX_TOKENS;
            default -> LlmReply.StopReason.OTHER;
        };
    }

    private static Message toBedrock(ChatMessage m) {
        List<ContentBlock> blocks = m.parts().stream().map(p -> switch (p) {
            case ChatMessage.Text t -> ContentBlock.fromText(t.text());
            case ChatMessage.ToolCall c -> ContentBlock.fromToolUse(ToolUseBlock.builder()
                    .toolUseId(c.id()).name(c.name()).input(DocumentJson.toDocument(c.inputJson())).build());
            case ChatMessage.ToolResult r -> ContentBlock.fromToolResult(ToolResultBlock.builder()
                    .toolUseId(r.toolCallId())
                    .content(ToolResultContentBlock.fromJson(DocumentJson.toDocument(r.json())))
                    .status(r.error() ? ToolResultStatus.ERROR : ToolResultStatus.SUCCESS)
                    .build());
        }).toList();
        return Message.builder()
                .role(m.role() == ChatMessage.Role.USER ? ConversationRole.USER : ConversationRole.ASSISTANT)
                .content(blocks)
                .build();
    }

    private static Tool toTool(ToolDefinition def) {
        return Tool.fromToolSpec(ToolSpecification.builder()
                .name(def.name())
                .description(def.description())
                .inputSchema(ToolInputSchema.fromJson(DocumentJson.toDocument(def.inputSchemaJson())))
                .build());
    }
}
