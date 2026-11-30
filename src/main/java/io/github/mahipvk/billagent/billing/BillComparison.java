package io.github.mahipvk.billagent.billing;

import java.math.BigDecimal;
import java.util.List;

/**
 * Deterministic difference between two bills, computed in Java.
 * The model explains these numbers; it never calculates them.
 */
public record BillComparison(
        String accountId,
        String previousCycle,
        String currentCycle,
        BigDecimal previousTotal,
        BigDecimal currentTotal,
        BigDecimal difference,
        List<Change> changes,
        List<Finding> findings) {

    public record Change(String type, String category, String description, BigDecimal previousAmount,
                         BigDecimal currentAmount, BigDecimal delta, String lineItemId) {
    }

    /** A rule-based check result. LIKELY_ERROR findings are dispute candidates. */
    public record Finding(String severity, String rule, String explanation, String lineItemId, BigDecimal amount) {
    }
}
