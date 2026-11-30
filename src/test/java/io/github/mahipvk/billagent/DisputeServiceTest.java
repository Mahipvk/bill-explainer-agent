package io.github.mahipvk.billagent;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.billing.BillingRepository;
import io.github.mahipvk.billagent.billing.DisputeService;
import io.github.mahipvk.billagent.domain.Dispute;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DisputeServiceTest {

    private final DisputeService service = new DisputeService(new BillingRepository(new ObjectMapper()));

    @Test
    void disputeStartsPendingAndOnlyAReviewerDecides() {
        Dispute d = service.open("ACC-1002", "2026-10", "1002-09-04", "Trade-in credit missing");
        assertThat(d.status()).isEqualTo(Dispute.Status.PENDING_APPROVAL);
        assertThat(d.amount()).isEqualByComparingTo("11.11");

        Dispute approved = service.decide(d.disputeId(), true, "reviewer@example.com");
        assertThat(approved.status()).isEqualTo(Dispute.Status.APPROVED);
        assertThatThrownBy(() -> service.decide(d.disputeId(), false, "someone"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsDuplicatesAndOtherAccountsLineItems() {
        service.open("ACC-1003", "2026-10", "1003-10-03", "Activation fee");
        assertThatThrownBy(() -> service.open("ACC-1003", "2026-10", "1003-10-03", "again"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DSP-0001").hasMessageContaining("$35.00");
        assertThatThrownBy(() -> service.open("ACC-1001", "2026-10", "1003-10-03", "not mine"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void discardRemovesOnlyTheGivenDisputes() {
        Dispute keep = service.open("ACC-1002", "2026-10", "1002-09-04", "Trade-in credit missing");
        Dispute drop = service.open("ACC-1003", "2026-10", "1003-10-03", "Activation fee");
        service.discard(java.util.List.of(drop.disputeId()));
        assertThat(service.all()).extracting(Dispute::disputeId).containsExactly(keep.disputeId());
    }
}
