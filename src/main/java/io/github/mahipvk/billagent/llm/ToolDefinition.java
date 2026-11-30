package io.github.mahipvk.billagent.llm;

/** A tool the model may call. inputSchemaJson is a JSON Schema object. */
public record ToolDefinition(String name, String description, String inputSchemaJson) {
}
