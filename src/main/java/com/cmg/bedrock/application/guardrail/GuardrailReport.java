package com.cmg.bedrock.application.guardrail;

import java.util.Map;
import java.util.Set;

/**
 * What the guardrails did for one request.
 *
 * @param redactions number of input values masked before the model call, per type
 * @param flags interventions applied to the input or the model output
 */
public record GuardrailReport(Map<RedactionType, Integer> redactions, Set<GuardrailFlag> flags) {

  public GuardrailReport {
    redactions = Map.copyOf(redactions);
    flags = Set.copyOf(flags);
  }
}
