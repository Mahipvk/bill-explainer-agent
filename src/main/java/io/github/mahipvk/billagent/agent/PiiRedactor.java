package io.github.mahipvk.billagent.agent;

import java.util.regex.Pattern;

/**
 * Defense in depth before the Bedrock Guardrail: masks phone numbers, card numbers, SSNs and
 * emails in customer text so they are never sent to the model.
 */
public final class PiiRedactor {

    private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){13,16}\\b");
    private static final Pattern SSN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern PHONE = Pattern.compile("\\(?\\b\\d{3}\\)?[ .-]?\\d{3}[ .-]?(\\d{4})\\b");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");

    private PiiRedactor() {
    }

    public static String redact(String text) {
        String out = CARD.matcher(text).replaceAll("[CARD]");
        out = SSN.matcher(out).replaceAll("[SSN]");
        out = PHONE.matcher(out).replaceAll("***-***-$1");
        out = EMAIL.matcher(out).replaceAll("[EMAIL]");
        return out;
    }
}
