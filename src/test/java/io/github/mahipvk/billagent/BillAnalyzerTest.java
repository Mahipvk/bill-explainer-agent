package io.github.mahipvk.billagent;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.mahipvk.billagent.billing.BillAnalyzer;
import io.github.mahipvk.billagent.billing.BillComparison;
import io.github.mahipvk.billagent.billing.BillingRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class BillAnalyzerTest {

    private final BillAnalyzer analyzer = new BillAnalyzer(new BillingRepository(new ObjectMapper()));

    @Test
    void explainsRoamingAndRemovedAutoPayDiscount() {
        BillComparison c = analyzer.compare("ACC-1001", "2026-09", "2026-10").orElseThrow();
        assertThat(c.previousTotal()).isEqualByComparingTo("81.40");
        assertThat(c.currentTotal()).isEqualByComparingTo("143.10");
        assertThat(c.difference()).isEqualByComparingTo("61.70");
        assertThat(c.changes()).extracting(BillComparison.Change::category).contains("ROAMING", "CREDIT", "TAX_FEE");
        assertThat(c.findings()).extracting(BillComparison.Finding::rule)
                .containsExactlyInAnyOrder("AUTOPAY_DISCOUNT_REMOVED", "ROAMING_PER_DAY");
        assertThat(c.findings()).allMatch(f -> f.severity().equals("EXPECTED"));
    }

    @Test
    void flagsMissingTradeInCreditButAcceptsCorrectOverage() {
        BillComparison c = analyzer.compare("ACC-1002", "2026-09", "2026-10").orElseThrow();
        assertThat(c.findings()).anySatisfy(f -> {
            assertThat(f.rule()).isEqualTo("TRADE_IN_CREDIT_MISSING");
            assertThat(f.severity()).isEqualTo("LIKELY_ERROR");
            assertThat(f.amount()).isEqualByComparingTo("11.11");
            assertThat(f.lineItemId()).isEqualTo("1002-09-04");
        });
        assertThat(c.findings()).anySatisfy(f -> {
            assertThat(f.rule()).isEqualTo("OVERAGE_RATE_CHECK");
            assertThat(f.severity()).isEqualTo("EXPECTED");
        });
        // The installment counter changed (14 -> 15 of 36) but the amount did not, so it is not a change.
        assertThat(c.changes()).noneMatch(ch -> ch.category().equals("DEVICE"));
    }

    @Test
    void flagsActivationFeeWithoutNewLine() {
        BillComparison c = analyzer.compare("ACC-1003", "2026-09", "2026-10").orElseThrow();
        assertThat(c.difference()).isEqualByComparingTo(new BigDecimal("35.00"));
        assertThat(c.findings()).singleElement().satisfies(f -> {
            assertThat(f.rule()).isEqualTo("ACTIVATION_FEE_WITHOUT_NEW_LINE");
            assertThat(f.severity()).isEqualTo("LIKELY_ERROR");
        });
    }

    @Test
    void unknownCycleReturnsEmpty() {
        assertThat(analyzer.compare("ACC-1001", "2026-01", "2026-10")).isEmpty();
    }
}
