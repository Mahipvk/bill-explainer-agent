package io.github.mahipvk.billagent.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A billing dispute. The agent may only OPEN a dispute; a human reviewer approves or rejects it.
 * This keeps money-moving actions out of the model's hands (OWASP LLM06, excessive agency).
 */
public record Dispute(
        String disputeId,
        String accountId,
        String cycle,
        String lineItemId,
        BigDecimal amount,
        String reason,
        Status status,
        Instant openedAt,
        String decidedBy) {

    public enum Status { PENDING_APPROVAL, APPROVED, REJECTED }

    public Dispute withDecision(Status newStatus, String reviewer) {
        return new Dispute(disputeId, accountId, cycle, lineItemId, amount, reason, newStatus, openedAt, reviewer);
    }
}
