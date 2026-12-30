package com.cmg.bedrock.application.engine;

import com.cmg.bedrock.application.guardrail.RedactionResult;
import com.cmg.bedrock.application.guardrail.Redactor;
import com.cmg.bedrock.application.json.JsonText;
import com.cmg.bedrock.application.json.StrictJson;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Output guardrail: turns raw model text into a validated, typed object or rejects it.
 *
 * <p>Model output is untrusted. It is accepted only if it contains a single JSON object that binds
 * strictly to the expected type (no unknown properties, no type coercion, known enum values only)
 * and satisfies that type's Bean Validation constraints. String values are re-scanned for sensitive
 * data before binding.
 */
@Component
public final class ModelOutputParser {

  private final Validator validator;
  private final Redactor redactor;

  public ModelOutputParser(Validator validator, Redactor redactor) {
    this.validator = validator;
    this.redactor = redactor;
  }

  public <O> ParseResult<O> parse(String modelText, Class<O> type) {
    int start = modelText.indexOf('{');
    int end = modelText.lastIndexOf('}');
    if (start < 0 || end < start) {
      return new ParseResult.Invalid<>("no JSON object in model output");
    }

    JsonNode tree;
    try {
      tree = StrictJson.parse(modelText.substring(start, end + 1));
    } catch (JsonProcessingException e) {
      return new ParseResult.Invalid<>("model output is not well-formed JSON");
    }

    AtomicBoolean redacted = new AtomicBoolean();
    JsonNode scrubbed =
        JsonText.rewrite(
            tree,
            text -> {
              RedactionResult result = redactor.redact(text);
              if (result.redacted()) {
                redacted.set(true);
              }
              return result.text();
            });

    O value;
    try {
      value = StrictJson.fromTree(scrubbed, type);
    } catch (JsonMappingException e) {
      return new ParseResult.Invalid<>("model output does not match schema at " + path(e));
    } catch (JsonProcessingException e) {
      return new ParseResult.Invalid<>("model output does not match schema");
    }

    Set<ConstraintViolation<O>> violations = validator.validate(value);
    if (!violations.isEmpty()) {
      String paths =
          violations.stream()
              .map(violation -> violation.getPropertyPath().toString())
              .sorted()
              .distinct()
              .collect(Collectors.joining(", "));
      return new ParseResult.Invalid<>("model output violates constraints at " + paths);
    }
    return new ParseResult.Valid<>(value, redacted.get());
  }

  private static String path(JsonMappingException e) {
    String path =
        e.getPath().stream()
            .map(reference ->
                reference.getFieldName() != null
                    ? reference.getFieldName()
                    : "[" + reference.getIndex() + "]")
            .collect(Collectors.joining("."));
    return path.isEmpty() ? "<root>" : path;
  }
}
