package io.github.mahipvk.billagent;

import io.github.mahipvk.billagent.agent.BillAgent;
import io.github.mahipvk.billagent.agent.EvalService;
import io.github.mahipvk.billagent.agent.GroundingChecker;
import io.github.mahipvk.billagent.agent.ModelRouter;
import io.github.mahipvk.billagent.agent.PiiRedactor;
import io.github.mahipvk.billagent.llm.BedrockProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GuardsTest {

    @Test
    void groundingAcceptsToolAmountsAndTheirDifferences() {
        List<String> tools = List.of("{\"previousTotal\":81.40,\"currentTotal\":143.10,\"roaming\":40.00}");
        assertThat(GroundingChecker.check("Your bill rose $61.70, mainly $40.00 of roaming.", tools).grounded()).isTrue();
    }

    @Test
    void groundingRejectsInventedAmounts() {
        List<String> tools = List.of("{\"currentTotal\":143.10}");
        GroundingChecker.Result r = GroundingChecker.check("You were charged $99.99 for roaming.", tools);
        assertThat(r.grounded()).isFalse();
        assertThat(r.ungroundedAmounts()).containsExactly("$99.99");
    }

    @Test
    void redactsPiiBeforeTheModelSeesIt() {
        String out = PiiRedactor.redact("My number is 571-555-4410, card 4111 1111 1111 1111, email a.b@mail.com, SSN 123-45-6789");
        assertThat(out).contains("***-***-4410", "[CARD]", "[EMAIL]", "[SSN]")
                .doesNotContain("571-555", "4111 1111", "a.b@mail.com", "123-45-6789");
    }

    @Test
    void routesSimpleQuestionsToTheCheaperModel() {
        ModelRouter router = new ModelRouter(new BedrockProperties("us-east-1", "fast", "smart", "", "1", 800));
        assertThat(router.route("What plan am I on?").tier()).isEqualTo("FAST");
        assertThat(router.route("Why did my bill go up?").tier()).isEqualTo("SMART");
        assertThat(router.route("Please dispute this charge").tier()).isEqualTo("SMART");
    }

    @Test
    void modelThinkingIsNeverShownToTheCustomer() {
        assertThat(BillAgent.stripThinking("<thinking>check cycles</thinking>\nYour bill rose $40.00."))
                .isEqualTo("Your bill rose $40.00.");
        assertThat(BillAgent.stripThinking("Answer. <thinking>unterminated")).isEqualTo("Answer.");
    }

    @Test
    void evalComparesAmountsNumerically() {
        assertThat(EvalService.amountsIn("a $45 overage and a $11.11 credit"))
                .containsExactlyInAnyOrder(new BigDecimal("45.00"), new BigDecimal("11.11"));
    }
}
