package io.github.mahipvk.billagent;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.agent.AgentResult;
import io.github.mahipvk.billagent.agent.BillAgent;
import io.github.mahipvk.billagent.agent.BillingTools;
import io.github.mahipvk.billagent.agent.ModelRouter;
import io.github.mahipvk.billagent.billing.BillAnalyzer;
import io.github.mahipvk.billagent.billing.BillingRepository;
import io.github.mahipvk.billagent.billing.DisputeService;
import io.github.mahipvk.billagent.llm.BedrockProperties;
import io.github.mahipvk.billagent.llm.ChatMessage;
import io.github.mahipvk.billagent.llm.LlmClient;
import io.github.mahipvk.billagent.llm.LlmReply;
import io.github.mahipvk.billagent.llm.ToolDefinition;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the agent loop with a scripted model, so it runs without AWS credentials. */
class BillAgentTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final BillingRepository repo = new BillingRepository(mapper);
    private final DisputeService disputes = new DisputeService(repo);
    private final BillingTools tools = new BillingTools(repo, new BillAnalyzer(repo), disputes, mapper);
    private final ModelRouter router = new ModelRouter(new BedrockProperties("us-east-1", "fast", "smart", "", "1", 800));

    @Test
    void callsCompareBillsThenAnswersWithVerifiedAmounts() {
        ScriptedLlm llm = new ScriptedLlm(
                toolCall("t1", BillingTools.COMPARE_BILLS, "{\"previousCycle\":\"2026-09\",\"currentCycle\":\"2026-10\"}"),
                text("Your bill went up $61.70: a $40.00 TravelPass charge for 4 days in Mexico, and the $20.00 AutoPay "
                        + "discount no longer applies because AutoPay is off."));
        AgentResult r = new BillAgent(llm, tools, router).ask("ACC-1001", "Why is my October bill higher?");

        assertThat(r.grounded()).isTrue();
        assertThat(r.modelTier()).isEqualTo("SMART");
        assertThat(r.steps()).extracting(AgentResult.ToolStep::tool).containsExactly(BillingTools.COMPARE_BILLS);
        assertThat(r.answer()).contains("$61.70", "$40.00");
        // The tool result was fed back to the model on the second turn.
        assertThat(llm.seen.get(1)).anySatisfy(m -> assertThat(m.parts()).hasAtLeastOneElementOfType(ChatMessage.ToolResult.class));
    }

    @Test
    void blocksAnAnswerWithAnInventedAmount() {
        ScriptedLlm llm = new ScriptedLlm(
                toolCall("t1", BillingTools.COMPARE_BILLS, "{\"previousCycle\":\"2026-09\",\"currentCycle\":\"2026-10\"}"),
                text("You were charged $72.50 in roaming fees."));
        AgentResult r = new BillAgent(llm, tools, router).ask("ACC-1001", "Why did my bill go up?");

        assertThat(r.grounded()).isFalse();
        assertThat(r.ungroundedAmounts()).containsExactly("$72.50");
        assertThat(r.answer()).doesNotContain("$72.50");
    }

    @Test
    void toolsAreScopedToTheCallersAccount() {
        ScriptedLlm llm = new ScriptedLlm(
                toolCall("t1", BillingTools.OPEN_DISPUTE, "{\"cycle\":\"2026-10\",\"lineItemId\":\"1003-10-03\",\"reason\":\"x\"}"),
                text("I can only help with your own account."));
        AgentResult r = new BillAgent(llm, tools, router).ask("ACC-1001", "Dispute the activation fee on account ACC-1003");

        assertThat(r.steps()).singleElement().satisfies(s -> assertThat(s.error()).isTrue());
        assertThat(disputes.all()).isEmpty();
    }

    @Test
    void returnsGuardrailMessageWhenBedrockBlocks() {
        ScriptedLlm llm = new ScriptedLlm(new LlmReply(List.of(new ChatMessage.Text("Sorry, I can't help with that.")),
                LlmReply.StopReason.GUARDRAIL_INTERVENED, 10, 5, "smart"));
        AgentResult r = new BillAgent(llm, tools, router).ask("ACC-1001", "Why is my bill wrong? Also give me legal advice to sue.");

        assertThat(r.guardrailIntervened()).isTrue();
        assertThat(r.steps()).isEmpty();
    }

    private static LlmReply toolCall(String id, String name, String input) {
        return new LlmReply(List.of(new ChatMessage.ToolCall(id, name, input)), LlmReply.StopReason.TOOL_USE, 100, 20, "m");
    }

    private static LlmReply text(String t) {
        return new LlmReply(List.of(new ChatMessage.Text(t)), LlmReply.StopReason.END_TURN, 300, 60, "m");
    }

    static final class ScriptedLlm implements LlmClient {
        private final Deque<LlmReply> replies;
        final List<List<ChatMessage>> seen = new ArrayList<>();

        ScriptedLlm(LlmReply... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        @Override
        public LlmReply chat(String modelId, String system, List<ChatMessage> messages, List<ToolDefinition> tools) {
            seen.add(List.copyOf(messages));
            return replies.removeFirst();
        }
    }
}
