package io.github.mahipvk.billagent.billing;

import io.github.mahipvk.billagent.domain.Dispute;
import io.github.mahipvk.billagent.domain.LineItem;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Disputes start as PENDING_APPROVAL. Only a human reviewer (via the API) can approve or reject. */
@Service
public class DisputeService {

    private final BillingRepository repository;
    private final Map<String, Dispute> disputes = new ConcurrentHashMap<>();
    private final AtomicInteger sequence = new AtomicInteger(1);

    public DisputeService(BillingRepository repository) {
        this.repository = repository;
    }

    /**
     * Opens a dispute for a line item that exists on the given bill. For a missing credit,
     * pass the line item id from the previous cycle; the dispute amount is that credit.
     */
    public Dispute open(String accountId, String cycle, String lineItemId, String reason) {
        LineItem item = findLineItem(accountId, lineItemId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown line item " + lineItemId + " for " + accountId));
        Optional<Dispute> existing = disputes.values().stream()
                .filter(d -> d.accountId().equals(accountId) && d.lineItemId().equals(lineItemId)
                        && d.status() != Dispute.Status.REJECTED)
                .findFirst();
        if (existing.isPresent()) {
            Dispute d = existing.get();
            throw new IllegalStateException("Dispute " + d.disputeId() + " for " + lineItemId + " ($"
                    + d.amount().setScale(2, java.math.RoundingMode.HALF_UP) + ") is already open, status " + d.status());
        }
        String id = "DSP-" + String.format("%04d", sequence.getAndIncrement());
        Dispute dispute = new Dispute(id, accountId, cycle, lineItemId, item.amount().abs(), reason,
                Dispute.Status.PENDING_APPROVAL, Instant.now(), null);
        disputes.put(id, dispute);
        return dispute;
    }

    public Dispute decide(String disputeId, boolean approve, String reviewer) {
        Dispute d = Optional.ofNullable(disputes.get(disputeId))
                .orElseThrow(() -> new IllegalArgumentException("Unknown dispute " + disputeId));
        if (d.status() != Dispute.Status.PENDING_APPROVAL) {
            throw new IllegalStateException("Dispute " + disputeId + " is already " + d.status());
        }
        Dispute decided = d.withDecision(approve ? Dispute.Status.APPROVED : Dispute.Status.REJECTED, reviewer);
        disputes.put(disputeId, decided);
        return decided;
    }

    /** Removes the given disputes; used by the evaluation harness to undo disputes it opened. */
    public void discard(java.util.Collection<String> disputeIds) {
        disputeIds.forEach(disputes::remove);
    }

    public List<Dispute> all() {
        return new ArrayList<>(disputes.values());
    }

    private Optional<LineItem> findLineItem(String accountId, String lineItemId) {
        return repository.cycles(accountId).stream()
                .flatMap(c -> repository.bill(accountId, c).stream())
                .flatMap(b -> b.lineItems().stream())
                .filter(i -> i.lineItemId().equals(lineItemId))
                .findFirst();
    }
}
