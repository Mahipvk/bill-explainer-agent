package io.github.mahipvk.billagent.domain;

/** Synthetic customer account. No real customer data is used anywhere in this project. */
public record Account(String accountId, String holderFirstName, String planId, int lines, boolean autoPay) {
}
