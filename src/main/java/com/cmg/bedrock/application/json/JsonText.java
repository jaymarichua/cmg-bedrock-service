package com.cmg.bedrock.application.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.function.UnaryOperator;

/** Applies a transformation to every string value of a JSON tree, leaving its shape unchanged. */
public final class JsonText {

  private JsonText() {}

  /**
   * Returns a copy of {@code node} in which each string value has been passed through {@code fn}.
   */
  public static JsonNode rewrite(JsonNode node, UnaryOperator<String> fn) {
    if (node.isTextual()) {
      return JsonNodeFactory.instance.textNode(fn.apply(node.textValue()));
    }
    if (node.isObject()) {
      ObjectNode copy = JsonNodeFactory.instance.objectNode();
      node.properties().forEach(field -> copy.set(field.getKey(), rewrite(field.getValue(), fn)));
      return copy;
    }
    if (node.isArray()) {
      ArrayNode copy = JsonNodeFactory.instance.arrayNode();
      node.forEach(element -> copy.add(rewrite(element, fn)));
      return copy;
    }
    return node;
  }
}
