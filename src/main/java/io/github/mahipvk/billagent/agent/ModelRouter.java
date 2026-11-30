package io.github.mahipvk.billagent.agent;

import io.github.mahipvk.billagent.llm.BedrockProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Cost-aware model routing: simple lookups go to the fast, cheap model; multi-step reasoning
 * (comparisons, disputes, "why") goes to the stronger model.
 */
@Component
public class ModelRouter {

    private static final Pattern COMPLEX = Pattern.compile(
            "\\b(why|compare|difference|higher|increase|went up|dispute|wrong|error|overcharg\\w*|refund)\\b");

    private final BedrockProperties props;

    public ModelRouter(BedrockProperties props) {
        this.props = props;
    }

    public Route route(String question) {
        boolean complex = COMPLEX.matcher(question.toLowerCase(Locale.ROOT)).find();
        return complex ? new Route(props.smartModelId(), "SMART") : new Route(props.fastModelId(), "FAST");
    }

    public record Route(String modelId, String tier) {
    }
}
