package com.cmg.bedrock.application.guardrail;

import java.util.Map;

/**
 * A command whose free text has been redacted and neutralised, and is therefore safe to place in a
 * prompt.
 *
 * @param value the sanitised copy of the command
 * @param redactions number of values masked, per type
 * @param injectionSuspected whether any text matched a prompt-injection heuristic
 */
public record SanitisedInput<C>(
    C value, Map<RedactionType, Integer> redactions, boolean injectionSuspected) {

  public SanitisedInput {
    redactions = Map.copyOf(redactions);
  }
}
