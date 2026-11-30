package io.github.mahipvk.billagent.api;

import io.github.mahipvk.billagent.agent.AgentResult;
import io.github.mahipvk.billagent.agent.BillAgent;
import io.github.mahipvk.billagent.agent.EvalService;
import io.github.mahipvk.billagent.billing.DisputeService;
import io.github.mahipvk.billagent.domain.Dispute;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class BillController {

    private final BillAgent agent;
    private final DisputeService disputes;
    private final EvalService evals;

    public BillController(BillAgent agent, DisputeService disputes, EvalService evals) {
        this.agent = agent;
        this.disputes = disputes;
        this.evals = evals;
    }

    /** In a real deployment accountId comes from the authenticated session, never from the request body. */
    @PostMapping("/ask")
    public AgentResult ask(@Valid @RequestBody AskRequest request) {
        return agent.ask(request.accountId(), request.question());
    }

    @GetMapping("/disputes")
    public List<Dispute> disputes() {
        return disputes.all();
    }

    /** Human-in-the-loop: only a reviewer can approve or reject what the agent opened. */
    @PostMapping("/disputes/{id}/decision")
    public Dispute decide(@PathVariable String id, @Valid @RequestBody DecisionRequest request) {
        return disputes.decide(id, request.approve(), request.reviewer());
    }

    @PostMapping("/evals")
    public EvalService.Report runEvals() {
        return evals.run();
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> badRequest(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(software.amazon.awssdk.core.exception.SdkException.class)
    public ResponseEntity<Map<String, String>> bedrockUnavailable(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error",
                "Amazon Bedrock call failed. Check AWS credentials, region and model access. Detail: " + e.getMessage()));
    }

    public record AskRequest(@NotBlank String accountId, @NotBlank @Size(max = 1000) String question) {
    }

    public record DecisionRequest(boolean approve, @NotBlank String reviewer) {
    }
}
