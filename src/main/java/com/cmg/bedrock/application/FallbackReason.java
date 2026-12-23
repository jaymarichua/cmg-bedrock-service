package com.cmg.bedrock.application;

import com.cmg.bedrock.application.port.FailureKind;

/** Why a response was produced by the deterministic fallback instead of the model. */
public enum FallbackReason {
  MODEL_THROTTLED,
  MODEL_TIMEOUT,
  MODEL_UNAVAILABLE,
  MODEL_ACCESS_DENIED,
  MODEL_REQUEST_REJECTED,
  CONTENT_BLOCKED,
  CIRCUIT_OPEN,
  INVALID_MODEL_OUTPUT;

  public static FallbackReason from(FailureKind kind) {
    return switch (kind) {
      case THROTTLED -> MODEL_THROTTLED;
      case TIMEOUT -> MODEL_TIMEOUT;
      case UNAVAILABLE -> MODEL_UNAVAILABLE;
      case ACCESS_DENIED -> MODEL_ACCESS_DENIED;
      case INVALID_REQUEST -> MODEL_REQUEST_REJECTED;
      case CONTENT_BLOCKED -> CONTENT_BLOCKED;
      case CIRCUIT_OPEN -> CIRCUIT_OPEN;
    };
  }
}
