package io.github.mahipvk.billagent.agent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every dollar amount in the answer must appear in a tool result (or be a difference of two of them).
 * Catches a model that invents or miscalculates money before the answer reaches the customer.
 */
public final class GroundingChecker {

    private static final Pattern DOLLARS = Pattern.compile("\\$\\s?(-?[0-9][0-9,]*(?:\\.[0-9]{1,2})?)");
    private static final Pattern NUMBERS = Pattern.compile("-?[0-9]+(?:\\.[0-9]+)?");

    private GroundingChecker() {
    }

    public static Result check(String answer, List<String> toolResultsJson) {
        Set<BigDecimal> known = new HashSet<>();
        for (String json : toolResultsJson) {
            Matcher m = NUMBERS.matcher(json);
            while (m.find()) {
                known.add(norm(new BigDecimal(m.group())));
            }
        }
        Set<BigDecimal> derived = new HashSet<>(known);
        List<BigDecimal> base = new ArrayList<>(known);
        for (int i = 0; i < base.size() && base.size() < 400; i++) {
            for (int j = 0; j < base.size(); j++) {
                derived.add(norm(base.get(i).subtract(base.get(j))));
                derived.add(norm(base.get(i).add(base.get(j))));
            }
        }
        List<String> ungrounded = new ArrayList<>();
        Matcher m = DOLLARS.matcher(answer);
        while (m.find()) {
            BigDecimal amount = norm(new BigDecimal(m.group(1).replace(",", "")));
            if (!derived.contains(amount) && !derived.contains(amount.negate())) {
                ungrounded.add("$" + m.group(1));
            }
        }
        return new Result(ungrounded.isEmpty(), ungrounded);
    }

    private static BigDecimal norm(BigDecimal v) {
        return v.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    public record Result(boolean grounded, List<String> ungroundedAmounts) {
    }
}
