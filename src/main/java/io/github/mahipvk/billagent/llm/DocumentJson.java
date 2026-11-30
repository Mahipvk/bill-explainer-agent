package io.github.mahipvk.billagent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import software.amazon.awssdk.core.SdkNumber;
import software.amazon.awssdk.core.document.Document;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Converts between Jackson JSON and the AWS SDK Document type used by the Converse API. */
final class DocumentJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DocumentJson() {
    }

    static Document toDocument(String json) {
        try {
            return toDocument(MAPPER.readTree(json));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON: " + json, e);
        }
    }

    static Document toDocument(JsonNode node) {
        if (node == null || node.isNull()) {
            return Document.fromNull();
        }
        if (node.isBoolean()) {
            return Document.fromBoolean(node.booleanValue());
        }
        if (node.isNumber()) {
            return Document.fromNumber(SdkNumber.fromBigDecimal(node.decimalValue()));
        }
        if (node.isTextual()) {
            return Document.fromString(node.textValue());
        }
        if (node.isArray()) {
            List<Document> list = new ArrayList<>();
            node.forEach(n -> list.add(toDocument(n)));
            return Document.fromList(list);
        }
        Map<String, Document> map = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> it = node.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            map.put(e.getKey(), toDocument(e.getValue()));
        }
        return Document.fromMap(map);
    }

    static String toJson(Document doc) {
        try {
            return MAPPER.writeValueAsString(toNode(doc));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode toNode(Document doc) {
        JsonNodeFactory f = JsonNodeFactory.instance;
        if (doc == null || doc.isNull()) {
            return f.nullNode();
        }
        if (doc.isBoolean()) {
            return f.booleanNode(doc.asBoolean());
        }
        if (doc.isNumber()) {
            return f.numberNode(doc.asNumber().bigDecimalValue());
        }
        if (doc.isString()) {
            return f.textNode(doc.asString());
        }
        if (doc.isList()) {
            ArrayNode arr = f.arrayNode();
            doc.asList().forEach(d -> arr.add(toNode(d)));
            return arr;
        }
        ObjectNode obj = f.objectNode();
        doc.asMap().forEach((k, v) -> obj.set(k, toNode(v)));
        return obj;
    }
}
