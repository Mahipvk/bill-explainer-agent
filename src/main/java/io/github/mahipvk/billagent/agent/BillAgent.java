package io.github.mahipvk.billagent.agent;

import io.github.mahipvk.billagent.llm.ChatMessage;
import io.github.mahipvk.billagent.llm.LlmClient;
import io.github.mahipvk.billagent.llm.LlmReply;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Tool-using agent loop on the Bedrock Converse API:
 * route model, call model, run requested tools, feed results back, repeat until a final answer,
 * then verify every dollar amount against tool output.
 */
@Service
public class BillAgent {

    static final int MAX_TURNS = 6;
    static final String FALLBACK =
            "I couldn't verify every amount in my answer against your bill, so I won't guess. "
                    + "Please check the itemized bill or contact a billing specialist.";

    private static final Logger log = LoggerFactory.getLogger(BillAgent.class);

    private static final String SYSTEM_PROMPT = """
            You are a telecom billing assistant. You explain the customer's bill in plain, friendly language.
            Rules:
            - Use tools for every fact. Never guess amounts, dates, or plan terms.
            - For "why did my bill change" questions, call compareBills for the two most recent cycles (use getBill to learn available cycles if needed).
            - Quote dollar amounts exactly as the tools return them, always with cents (write $45.00, not $45). Do not do your own arithmetic beyond what the tools give.
            - Month names in the question ("October", "this month", "last month") refer to the customer's available cycles listed below. Never ask the customer which year they mean.
            - Findings with severity LIKELY_ERROR are possible billing errors: tell the customer and offer to open a dispute.
            - Only call openDispute when the customer explicitly asks to dispute. Say that a human reviewer will decide.
            - Do not give legal or financial advice, and do not discuss other customers' accounts.
            - Keep answers under 150 words, with a short list of the charges that changed.
            """;

    /** Some models (e.g. Amazon Nova) emit chain-of-thought in <thinking> tags; the customer must never see it. */
    private static final Pattern THINKING = Pattern.compile("(?s)<thinking>.*?(</thinking>|$)");

    private final LlmClient llm;
    private final BillingTools tools;
    private final ModelRouter router;

    public BillAgent(LlmClient llm, BillingTools tools, ModelRouter router) {
        this.llm = llm;
        this.tools = tools;
        this.router = router;
    }

    public AgentResult ask(String accountId, String question) {
        long start = System.nanoTime();
        String safeQuestion = PiiRedactor.redact(question);
        ModelRouter.Route route = router.route(safeQuestion);

        List<String> cycles = tools.availableCycles(accountId);
        String systemPrompt = SYSTEM_PROMPT + "\nThis customer's available billing cycles (YYYY-MM): " + cycles
                + (cycles.isEmpty() ? "" : ". The current (most recent) cycle is " + cycles.get(cycles.size() - 1) + ".");

        List<ChatMessage> history = new ArrayList<>();
        history.add(ChatMessage.user(safeQuestion));
        List<AgentResult.ToolStep> steps = new ArrayList<>();
        List<String> toolOutputs = new ArrayList<>();
        int in = 0;
        int out = 0;

        for (int turn = 0; turn < MAX_TURNS; turn++) {
            LlmReply reply = llm.chat(route.modelId(), systemPrompt, history, tools.definitions());
            in += reply.inputTokens();
            out += reply.outputTokens();

            if (reply.stopReason() == LlmReply.StopReason.GUARDRAIL_INTERVENED) {
                return finish(textOf(reply), route, steps, true, List.of(), true, in, out, start);
            }

            history.add(new ChatMessage(ChatMessage.Role.ASSISTANT, reply.parts()));
            List<ChatMessage.Part> results = new ArrayList<>();
            for (ChatMessage.Part part : reply.parts()) {
                if (part instanceof ChatMessage.ToolCall call) {
                    BillingTools.ToolOutcome outcome = tools.execute(accountId, call.name(), call.inputJson());
                    steps.add(new AgentResult.ToolStep(call.name(), call.inputJson(), outcome.json(), outcome.error()));
                    if (!outcome.error()) {
                        toolOutputs.add(outcome.json());
                    }
                    results.add(new ChatMessage.ToolResult(call.id(), outcome.json(), outcome.error()));
                }
            }

            if (results.isEmpty()) {
                String answer = textOf(reply);
                GroundingChecker.Result g = GroundingChecker.check(answer, toolOutputs);
                if (!g.grounded()) {
                    log.warn("Ungrounded amounts {} in answer for {}", g.ungroundedAmounts(), accountId);
                    return finish(FALLBACK, route, steps, false, g.ungroundedAmounts(), false, in, out, start);
                }
                return finish(answer, route, steps, true, List.of(), false, in, out, start);
            }
            history.add(new ChatMessage(ChatMessage.Role.USER, results));
        }
        return finish("I need more steps than allowed to answer this. Please narrow the question.",
                route, steps, true, List.of(), false, in, out, start);
    }

    private static String textOf(LlmReply reply) {
        StringBuilder sb = new StringBuilder();
        reply.parts().forEach(p -> {
            if (p instanceof ChatMessage.Text t) {
                sb.append(t.text());
            }
        });
        return stripThinking(sb.toString());
    }

    public static String stripThinking(String text) {
        return THINKING.matcher(text).replaceAll("").trim();
    }

    private static AgentResult finish(String answer, ModelRouter.Route route, List<AgentResult.ToolStep> steps,
                                      boolean grounded, List<String> ungrounded, boolean guardrail,
                                      int in, int out, long start) {
        return new AgentResult(answer, route.tier(), route.modelId(), steps, grounded, ungrounded, guardrail,
                in, out, (System.nanoTime() - start) / 1_000_000);
    }
}
