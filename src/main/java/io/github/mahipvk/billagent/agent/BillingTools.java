package io.github.mahipvk.billagent.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.billing.BillAnalyzer;
import io.github.mahipvk.billagent.billing.BillingRepository;
import io.github.mahipvk.billagent.billing.DisputeService;
import io.github.mahipvk.billagent.llm.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * The only actions the agent can take. Each tool is scoped to the account the
 * caller is authenticated as: the model cannot read or dispute another customer's bill.
 */
@Component
public class BillingTools {

    public static final String GET_BILL = "getBill";
    public static final String COMPARE_BILLS = "compareBills";
    public static final String GET_PLAN_RULES = "getPlanRules";
    public static final String OPEN_DISPUTE = "openDispute";

    private final BillingRepository repository;
    private final BillAnalyzer analyzer;
    private final DisputeService disputes;
    private final ObjectMapper mapper;

    public BillingTools(BillingRepository repository, BillAnalyzer analyzer, DisputeService disputes, ObjectMapper mapper) {
        this.repository = repository;
        this.analyzer = analyzer;
        this.disputes = disputes;
        this.mapper = mapper;
    }

    /** Billing cycles (YYYY-MM, oldest first) that exist for this account; used to ground the prompt. */
    public List<String> availableCycles(String accountId) {
        return repository.cycles(accountId);
    }

    public List<ToolDefinition> definitions() {
        return List.of(
                new ToolDefinition(GET_BILL, "Get the itemized bill for one billing cycle of the customer's account.",
                        """
                        {"type":"object","properties":{"cycle":{"type":"string","description":"Billing cycle as YYYY-MM"}},"required":["cycle"]}"""),
                new ToolDefinition(COMPARE_BILLS,
                        "Compare two billing cycles. Returns totals, every added/removed/changed line item, and rule-based findings. "
                                + "Findings with severity LIKELY_ERROR are possible billing errors. Use this for any 'why did my bill change' question.",
                        """
                        {"type":"object","properties":{"previousCycle":{"type":"string"},"currentCycle":{"type":"string"}},"required":["previousCycle","currentCycle"]}"""),
                new ToolDefinition(GET_PLAN_RULES, "Get the customer's rate plan: price per line, data allowance, overage rate, discounts and plan rules.",
                        """
                        {"type":"object","properties":{}}"""),
                new ToolDefinition(OPEN_DISPUTE,
                        "Open a billing dispute for one line item ONLY when the customer asks you to and a compareBills finding marked it LIKELY_ERROR. "
                                + "The dispute goes to a human reviewer; you cannot approve credits.",
                        """
                        {"type":"object","properties":{"cycle":{"type":"string"},"lineItemId":{"type":"string"},"reason":{"type":"string"}},"required":["cycle","lineItemId","reason"]}"""));
    }

    /** Executes a tool for the authenticated account and returns a JSON result. */
    public ToolOutcome execute(String accountId, String name, String inputJson) {
        try {
            JsonNode in = mapper.readTree(inputJson == null || inputJson.isBlank() ? "{}" : inputJson);
            Object result = switch (name) {
                case GET_BILL -> repository.bill(accountId, text(in, "cycle"))
                        .map(b -> Map.of("bill", b, "total", b.total(), "availableCycles", repository.cycles(accountId)))
                        .orElseThrow(() -> new IllegalArgumentException("No bill for cycle " + text(in, "cycle")
                                + ". Available cycles: " + repository.cycles(accountId)));
                case COMPARE_BILLS -> analyzer.compare(accountId, text(in, "previousCycle"), text(in, "currentCycle"))
                        .orElseThrow(() -> new IllegalArgumentException("Cannot compare those cycles. Available cycles: "
                                + repository.cycles(accountId)));
                case GET_PLAN_RULES -> repository.account(accountId)
                        .flatMap(a -> repository.plan(a.planId()).map(p -> Map.of("plan", p, "lines", a.lines(), "autoPay", a.autoPay())))
                        .orElseThrow(() -> new IllegalArgumentException("Unknown account"));
                case OPEN_DISPUTE -> disputes.open(accountId, text(in, "cycle"), text(in, "lineItemId"), text(in, "reason"));
                default -> throw new IllegalArgumentException("Unknown tool " + name);
            };
            return new ToolOutcome(mapper.writeValueAsString(result), false);
        } catch (Exception e) {
            return new ToolOutcome("{\"error\":" + quote(e.getMessage()) + "}", true);
        }
    }

    private static String text(JsonNode in, String field) {
        JsonNode v = in.get(field);
        if (v == null || v.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required field '" + field + "'");
        }
        return v.asText();
    }

    private String quote(String s) {
        try {
            return mapper.writeValueAsString(s == null ? "error" : s);
        } catch (Exception e) {
            return "\"error\"";
        }
    }

    public record ToolOutcome(String json, boolean error) {
    }
}
