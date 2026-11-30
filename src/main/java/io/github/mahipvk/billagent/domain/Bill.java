package io.github.mahipvk.billagent.domain;

import java.math.BigDecimal;
import java.util.List;

public record Bill(String accountId, String cycle, String planId, List<LineItem> lineItems) {

    public BigDecimal total() {
        return lineItems.stream().map(LineItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
