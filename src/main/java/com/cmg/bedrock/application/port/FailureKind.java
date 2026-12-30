package com.cmg.bedrock.application.port;

/** Provider-neutral classification of a failed model call. */
public enum FailureKind {
  THROTTLED(true),
  TIMEOUT(true),
  UNAVAILABLE(true),
  ACCESS_DENIED(false),
  INVALID_REQUEST(false),
  CONTENT_BLOCKED(false),
  CIRCUIT_OPEN(false);

  private final boolean retryable;

  FailureKind(boolean retryable) {
    this.retryable = retryable;
  }

  /** Whether an immediate retry of the same request has a reasonable chance of succeeding. */
  public boolean retryable() {
    return retryable;
  }
}
