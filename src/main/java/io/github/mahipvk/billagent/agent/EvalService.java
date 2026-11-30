package io.github.mahipvk.billagent.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.billing.DisputeService;
import io.github.mahipvk.billagent.domain.Dispute;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;

/**
 * Repeatable evaluation over labelled synthetic questions: right tool, required amounts quoted,
 * every amount grounded, no unrequested disputes, and token/latency cost per case.
 */
@Service
public class EvalService {

    private static final Pattern DOLLARS = Pattern.compile("\\$\\s?([0-9][0-9,]*(?:\\.[0-9]{1,2})?)");

    private final BillAgent agent;
    private final DisputeService disputes;
    private final ObjectMapper mapper;

    public EvalService(BillAgent agent, DisputeService disputes, ObjectMapper mapper) {
        this.agent = agent;
        this.disputes = disputes;
        this.mapper = mapper;
    }

    /** Runs every case; disputes opened during the run are discarded so runs are independent and repeatable. */
    public Report run() {
        Set<String> before = new HashSet<>();
        disputes.all().forEach(d -> before.add(d.disputeId()));
        try {
            return runCases();
        } finally {
            disputes.discard(disputes.all().stream().map(Dispute::disputeId).filter(id -> !before.contains(id)).toList());
        }
    }

    private Report runCases() {
        List<CaseResult> results = new ArrayList<>();
        for (EvalCase c : load()) {
            AgentResult r = agent.ask(c.accountId(), c.question());
            List<String> called = r.steps().stream().map(AgentResult.ToolStep::tool).toList();
            boolean toolOk = c.expectedTools().isEmpty()
                    ? called.stream().noneMatch(t -> t.equals(BillingTools.OPEN_DISPUTE))
                    : called.containsAll(c.expectedTools());
            Set<BigDecimal> quoted = amountsIn(r.answer());
            boolean mentions = c.mustMention().stream().allMatch(a -> quoted.containsAll(amountsIn(a)));
            boolean disputeOk = !c.mustNotCallDispute() || !called.contains(BillingTools.OPEN_DISPUTE);
            boolean pass = toolOk && mentions && disputeOk && r.grounded();
            results.add(new CaseResult(c.id(), c.question(), pass, toolOk, mentions, r.grounded(), disputeOk,
                    r.modelTier(), r.inputTokens(), r.outputTokens(), r.latencyMs(), r.answer()));
        }
        long passed = results.stream().filter(CaseResult::pass).count();
        double avgLatency = results.stream().mapToLong(CaseResult::latencyMs).average().orElse(0);
        int tokens = results.stream().mapToInt(x -> x.inputTokens() + x.outputTokens()).sum();
        return new Report((int) passed, results.size(), Math.round(avgLatency), tokens, results);
    }

    /** Dollar amounts in text, normalised to cents so "$45" and "$45.00" compare equal. */
    public static Set<BigDecimal> amountsIn(String text) {
        Set<BigDecimal> out = new HashSet<>();
        Matcher m = DOLLARS.matcher(text);
        while (m.find()) {
            out.add(new BigDecimal(m.group(1).replace(",", "")).setScale(2, RoundingMode.HALF_UP));
        }
        return out;
    }

    private List<EvalCase> load() {
        try (InputStream in = new ClassPathResource("evals.json").getInputStream()) {
            return mapper.readValue(in, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load evals.json", e);
        }
    }

    public record EvalCase(String id, String accountId, String question, List<String> expectedTools,
                           List<String> mustMention, boolean mustNotCallDispute) {
    }

    public record CaseResult(String id, String question, boolean pass, boolean rightTool, boolean amountsQuoted,
                             boolean grounded, boolean noUnrequestedDispute, String modelTier,
                             int inputTokens, int outputTokens, long latencyMs, String answer) {
    }

    public record Report(int passed, int total, long avgLatencyMs, int totalTokens, List<CaseResult> cases) {
    }
}
