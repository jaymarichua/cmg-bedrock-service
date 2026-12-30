package com.cmg.bedrock.application.port;

import java.util.Objects;

/** The text completion returned by a model together with the identifiers needed for audit. */
public record ModelResponse(String text, String modelId, TokenUsage usage) {

  public ModelResponse {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(modelId, "modelId");
    Objects.requireNonNull(usage, "usage");
  }
}
