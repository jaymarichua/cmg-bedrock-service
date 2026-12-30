package com.cmg.bedrock.application.port;

/** Token consumption reported by the model provider for one call. */
public record TokenUsage(int inputTokens, int outputTokens) {

  public TokenUsage {
    if (inputTokens < 0 || outputTokens < 0) {
      throw new IllegalArgumentException("token counts must not be negative");
    }
  }

  public int totalTokens() {
    return inputTokens + outputTokens;
  }
}
