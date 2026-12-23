package com.cmg.bedrock.application.port;

import java.util.Objects;

/** The single failure type raised by {@link BedrockGateway} implementations. */
public final class BedrockGatewayException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final FailureKind kind;

  public BedrockGatewayException(FailureKind kind, String message) {
    this(kind, message, null);
  }

  public BedrockGatewayException(FailureKind kind, String message, Throwable cause) {
    super(message, cause);
    this.kind = Objects.requireNonNull(kind, "kind");
  }

  public FailureKind kind() {
    return kind;
  }
}
