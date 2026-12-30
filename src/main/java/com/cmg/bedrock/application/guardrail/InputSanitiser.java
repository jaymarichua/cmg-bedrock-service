package com.cmg.bedrock.application.guardrail;

import com.cmg.bedrock.application.json.JsonText;
import com.cmg.bedrock.application.json.StrictJson;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * Produces a prompt-safe copy of a command before any model call.
 *
 * <p>Sanitisation is applied to every string in the command rather than to a hand-picked list of
 * fields, so a newly added field cannot bypass redaction by omission.
 */
@Component
public final class InputSanitiser {

  private final Redactor redactor;
  private final PromptInjectionDetector injectionDetector;

  public InputSanitiser(Redactor redactor, PromptInjectionDetector injectionDetector) {
    this.redactor = redactor;
    this.injectionDetector = injectionDetector;
  }

  public <C> SanitisedInput<C> sanitise(C command, Class<C> type) {
    Map<RedactionType, Integer> redactions = new EnumMap<>(RedactionType.class);
    AtomicBoolean injectionSuspected = new AtomicBoolean();

    JsonNode sanitised =
        JsonText.rewrite(
            StrictJson.toTree(command),
            text -> {
              if (injectionDetector.isSuspicious(text)) {
                injectionSuspected.set(true);
              }
              RedactionResult result =
                  redactor.redact(injectionDetector.neutraliseDelimiters(text));
              result.counts().forEach((kind, count) -> redactions.merge(kind, count, Integer::sum));
              return result.text();
            });

    try {
      return new SanitisedInput<>(
          StrictJson.fromTree(sanitised, type), redactions, injectionSuspected.get());
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(
          "Sanitised " + type.getSimpleName() + " could not be rebuilt", e);
    }
  }
}
