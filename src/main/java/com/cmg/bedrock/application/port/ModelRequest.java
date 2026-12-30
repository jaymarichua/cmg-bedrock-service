package com.cmg.bedrock.application.port;

import com.cmg.bedrock.domain.Workflow;
import java.util.Objects;

/**
 * A provider-neutral, single-turn model request. Prompts passed here must already be sanitised: the
 * gateway performs no redaction of its own.
 */
public record ModelRequest(
    Workflow workflow,
    String systemPrompt,
    String userPrompt,
    int maxOutputTokens,
    double temperature) {

  public ModelRequest {
    Objects.requireNonNull(workflow, "workflow");
    Objects.requireNonNull(systemPrompt, "systemPrompt");
    Objects.requireNonNull(userPrompt, "userPrompt");
    if (maxOutputTokens <= 0) {
      throw new IllegalArgumentException("maxOutputTokens must be positive");
    }
  }
}
