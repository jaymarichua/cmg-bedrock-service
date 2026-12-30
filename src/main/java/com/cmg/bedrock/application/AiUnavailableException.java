package com.cmg.bedrock.application;

import com.cmg.bedrock.domain.Workflow;

/** Raised when the model path failed and serving a deterministic fallback is disabled. */
public final class AiUnavailableException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final Workflow workflow;
  private final FallbackReason reason;

  public AiUnavailableException(Workflow workflow, FallbackReason reason) {
    super("AI workflow " + workflow.id() + " is unavailable: " + reason);
    this.workflow = workflow;
    this.reason = reason;
  }

  public Workflow workflow() {
    return workflow;
  }

  public FallbackReason reason() {
    return reason;
  }
}
