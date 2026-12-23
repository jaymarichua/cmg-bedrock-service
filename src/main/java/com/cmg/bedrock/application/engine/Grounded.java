package com.cmg.bedrock.application.engine;

import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import java.util.Set;

/**
 * A domain result derived from model output, with the interventions that grounding applied.
 *
 * @param flags output guardrail flags raised while grounding; empty if the output was used as-is
 */
public record Grounded<R>(R value, Set<GuardrailFlag> flags) {

  public Grounded {
    flags = Set.copyOf(flags);
  }
}
