package io.github.mahipvk.billagent.domain;

import java.math.BigDecimal;
import java.util.List;

/** A rate plan and the rules a customer can be billed under. */
public record Plan(
        String planId,
        String name,
        BigDecimal monthlyPricePerLine,
        BigDecimal dataAllowanceGb,
        BigDecimal overagePerGb,
        BigDecimal autoPayDiscountPerLine,
        List<String> rules) {
}
