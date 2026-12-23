package com.cmg.bedrock.application.guardrail;

import java.util.Map;

/**
 * Outcome of redacting one piece of text.
 *
 * @param text the text with sensitive values replaced by placeholders
 * @param counts number of replacements per type; never contains the redacted values themselves
 */
public record RedactionResult(String text, Map<RedactionType, Integer> counts) {

  public RedactionResult {
    counts = Map.copyOf(counts);
  }

  public boolean redacted() {
    return !counts.isEmpty();
  }
}
