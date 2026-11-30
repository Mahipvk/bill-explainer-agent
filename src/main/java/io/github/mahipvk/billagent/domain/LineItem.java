package io.github.mahipvk.billagent.domain;

import java.math.BigDecimal;

/** One charge or credit on a bill. Credits are negative amounts. */
public record LineItem(
        String lineItemId,
        String category,   // PLAN, OVERAGE, ROAMING, DEVICE, CREDIT, TAX_FEE, ONE_TIME
        String description,
        String lineNumber, // masked subscriber line, e.g. ***-***-4410
        BigDecimal amount) {
}
