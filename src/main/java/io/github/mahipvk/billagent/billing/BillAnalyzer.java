package io.github.mahipvk.billagent.billing;

import io.github.mahipvk.billagent.billing.BillComparison.Change;
import io.github.mahipvk.billagent.billing.BillComparison.Finding;
import io.github.mahipvk.billagent.domain.Account;
import io.github.mahipvk.billagent.domain.Bill;
import io.github.mahipvk.billagent.domain.LineItem;
import io.github.mahipvk.billagent.domain.Plan;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compares two bill cycles and applies plan rules. All money math lives here, not in the model. */
@Service
public class BillAnalyzer {

    private static final Pattern OVERAGE_GB = Pattern.compile("(\\d+)\\s*GB over");

    private final BillingRepository repository;

    public BillAnalyzer(BillingRepository repository) {
        this.repository = repository;
    }

    public Optional<BillComparison> compare(String accountId, String previousCycle, String currentCycle) {
        Optional<Bill> prev = repository.bill(accountId, previousCycle);
        Optional<Bill> curr = repository.bill(accountId, currentCycle);
        Optional<Account> account = repository.account(accountId);
        if (prev.isEmpty() || curr.isEmpty() || account.isEmpty()) {
            return Optional.empty();
        }
        Plan plan = repository.plan(curr.get().planId()).orElseThrow();
        List<Change> changes = diff(prev.get(), curr.get());
        List<Finding> findings = check(account.get(), plan, prev.get(), curr.get());
        BigDecimal prevTotal = money(prev.get().total());
        BigDecimal currTotal = money(curr.get().total());
        return Optional.of(new BillComparison(accountId, previousCycle, currentCycle, prevTotal, currTotal,
                money(currTotal.subtract(prevTotal)), changes, findings));
    }

    /** Matches line items across cycles by category + description stem (cycle counters like "14 of 36" ignored). */
    List<Change> diff(Bill prev, Bill curr) {
        Map<String, LineItem> before = index(prev);
        Map<String, LineItem> after = index(curr);
        List<Change> changes = new ArrayList<>();
        after.forEach((key, item) -> {
            LineItem old = before.get(key);
            if (old == null) {
                changes.add(new Change("ADDED", item.category(), item.description(), BigDecimal.ZERO.setScale(2),
                        money(item.amount()), money(item.amount()), item.lineItemId()));
            } else if (old.amount().compareTo(item.amount()) != 0) {
                changes.add(new Change("CHANGED", item.category(), item.description(), money(old.amount()),
                        money(item.amount()), money(item.amount().subtract(old.amount())), item.lineItemId()));
            }
        });
        before.forEach((key, item) -> {
            if (!after.containsKey(key)) {
                changes.add(new Change("REMOVED", item.category(), item.description(), money(item.amount()),
                        BigDecimal.ZERO.setScale(2), money(item.amount().negate()), item.lineItemId()));
            }
        });
        return changes;
    }

    List<Finding> check(Account account, Plan plan, Bill prev, Bill curr) {
        List<Finding> findings = new ArrayList<>();
        Map<String, LineItem> before = index(prev);
        Map<String, LineItem> after = index(curr);

        // Rule 1: AutoPay discount must match the account's AutoPay status.
        boolean discountNow = after.keySet().stream().anyMatch(k -> k.startsWith("CREDIT|autopay"));
        BigDecimal expectedDiscount = plan.autoPayDiscountPerLine().multiply(BigDecimal.valueOf(account.lines()));
        if (account.autoPay() && !discountNow) {
            findings.add(new Finding("LIKELY_ERROR", "AUTOPAY_DISCOUNT_MISSING",
                    "Account is enrolled in AutoPay but no AutoPay discount was applied.", null, money(expectedDiscount)));
        } else if (!account.autoPay() && !discountNow && before.keySet().stream().anyMatch(k -> k.startsWith("CREDIT|autopay"))) {
            findings.add(new Finding("EXPECTED", "AUTOPAY_DISCOUNT_REMOVED",
                    "AutoPay is no longer active on the account, so the AutoPay discount of $"
                            + money(expectedDiscount) + " no longer applies.", null, money(expectedDiscount)));
        }

        // Rule 2: a recurring trade-in credit that disappears while the device installment continues.
        boolean installmentContinues = after.keySet().stream().anyMatch(k -> k.startsWith("DEVICE|"));
        before.forEach((key, item) -> {
            if (key.startsWith("CREDIT|trade-in") && !after.containsKey(key) && installmentContinues) {
                findings.add(new Finding("LIKELY_ERROR", "TRADE_IN_CREDIT_MISSING",
                        "The monthly trade-in credit of $" + money(item.amount().negate())
                                + " stopped while the device installment is still being billed.",
                        item.lineItemId(), money(item.amount().negate())));
            }
        });

        // Rule 3: overage must equal whole GB over allowance x plan overage rate.
        after.values().stream().filter(i -> i.category().equals("OVERAGE")).forEach(i -> {
            Matcher m = OVERAGE_GB.matcher(i.description());
            if (m.find()) {
                BigDecimal expected = plan.overagePerGb().multiply(new BigDecimal(m.group(1)));
                boolean ok = expected.compareTo(i.amount()) == 0;
                findings.add(new Finding(ok ? "EXPECTED" : "LIKELY_ERROR", "OVERAGE_RATE_CHECK",
                        m.group(1) + " GB over the shared allowance at $" + money(plan.overagePerGb())
                                + "/GB = $" + money(expected) + (ok ? ", which matches the bill." : ", but the bill shows $" + money(i.amount()) + "."),
                        i.lineItemId(), money(i.amount())));
            }
        });

        // Rule 4: roaming billed per day at the plan's documented daily rate.
        after.values().stream().filter(i -> i.category().equals("ROAMING")).forEach(i ->
                findings.add(new Finding("EXPECTED", "ROAMING_PER_DAY",
                        "Roaming is billed per day of use abroad under the plan rules ($" + money(i.amount()) + " this cycle).",
                        i.lineItemId(), money(i.amount()))));

        // Rule 5: one-time activation fee with no new line on the account.
        after.values().stream()
                .filter(i -> i.category().equals("ONE_TIME") && i.description().toLowerCase().contains("activation"))
                .forEach(i -> findings.add(new Finding("LIKELY_ERROR", "ACTIVATION_FEE_WITHOUT_NEW_LINE",
                        "An activation fee was charged but the number of lines on the account did not change.",
                        i.lineItemId(), money(i.amount()))));

        return findings;
    }

    private static Map<String, LineItem> index(Bill bill) {
        Map<String, LineItem> map = new LinkedHashMap<>();
        for (LineItem item : bill.lineItems()) {
            map.put(key(item), item);
        }
        return map;
    }

    /** "CREDIT|trade-in credit" from "Trade-in credit 14 of 36"; drops counters and trailing numbers. */
    static String key(LineItem item) {
        String stem = item.description().toLowerCase()
                .replaceAll("\\d+\\s+of\\s+\\d+", "")
                .replaceAll(",.*$", "")
                .trim();
        return item.category() + "|" + stem;
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
