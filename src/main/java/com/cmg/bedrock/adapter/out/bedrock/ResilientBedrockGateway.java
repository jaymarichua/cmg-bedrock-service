package com.cmg.bedrock.adapter.out.bedrock;

import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Decorates a {@link BedrockGateway} with a bounded retry budget, a circuit breaker and per-attempt
 * metrics.
 *
 * <p>This is the only retry layer: the AWS SDK's own retries are disabled in live mode, so the
 * number of calls a single request can cause is exactly {@code maxAttempts} and cannot be
 * multiplied by nested retry loops. Only transient failures ({@link FailureKind#retryable()}) are
 * retried, with exponential backoff and jitter. The circuit breaker sits inside the retry so each
 * attempt is recorded, and an open circuit fails fast without consuming the retry budget.
 */
public final class ResilientBedrockGateway implements BedrockGateway {

  static final String CIRCUIT_BREAKER_NAME = "bedrock";

  private static final double BACKOFF_MULTIPLIER = 2.0;
  private static final double BACKOFF_JITTER = 0.5;

  private final BedrockGateway delegate;
  private final CircuitBreaker circuitBreaker;
  private final Retry retry;
  private final AiMetrics metrics;
  private final String mode;

  public ResilientBedrockGateway(
      BedrockGateway delegate,
      CircuitBreaker circuitBreaker,
      BedrockProperties.Resilience settings,
      AiMetrics metrics,
      BedrockProperties.Mode mode) {
    this.delegate = delegate;
    this.circuitBreaker = circuitBreaker;
    this.retry = Retry.of(CIRCUIT_BREAKER_NAME, retryConfig(settings));
    this.metrics = metrics;
    this.mode = mode.name().toLowerCase(Locale.ROOT);
  }

  static CircuitBreakerConfig circuitBreakerConfig(BedrockProperties.CircuitBreaker settings) {
    return CircuitBreakerConfig.custom()
        .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
        .slidingWindowSize(settings.slidingWindowSize())
        .minimumNumberOfCalls(settings.minimumCalls())
        .failureRateThreshold(settings.failureRateThreshold())
        .waitDurationInOpenState(settings.openDuration())
        .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls())
        .recordException(ResilientBedrockGateway::indicatesUnhealthyDependency)
        .build();
  }

  private static RetryConfig retryConfig(BedrockProperties.Resilience settings) {
    return RetryConfig.custom()
        .maxAttempts(settings.maxAttempts())
        .intervalFunction(
            IntervalFunction.ofExponentialRandomBackoff(
                settings.initialBackoff(),
                BACKOFF_MULTIPLIER,
                BACKOFF_JITTER,
                settings.maxBackoff()))
        .retryOnException(
            failure -> failure instanceof BedrockGatewayException e && e.kind().retryable())
        .build();
  }

  /**
   * A rejected or blocked request says nothing about the health of Bedrock, so it must not open the
   * circuit. Everything else, including access failures, does.
   */
  private static boolean indicatesUnhealthyDependency(Throwable failure) {
    return failure instanceof BedrockGatewayException e
        && e.kind() != FailureKind.INVALID_REQUEST
        && e.kind() != FailureKind.CONTENT_BLOCKED;
  }

  @Override
  public ModelResponse converse(ModelRequest request) {
    AtomicInteger attempts = new AtomicInteger();
    Supplier<ModelResponse> attempt = () -> attempt(request, attempts.getAndIncrement() > 0);
    Supplier<ModelResponse> guarded =
        Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(circuitBreaker, attempt));
    try {
      return guarded.get();
    } catch (CallNotPermittedException e) {
      metrics.bedrockError(request.workflow(), FailureKind.CIRCUIT_OPEN);
      throw new BedrockGatewayException(
          FailureKind.CIRCUIT_OPEN, "Bedrock circuit breaker is open; call not attempted", e);
    }
  }

  private ModelResponse attempt(ModelRequest request, boolean isRetry) {
    if (isRetry) {
      metrics.bedrockRetry(request.workflow());
    }
    long startedAt = System.nanoTime();
    try {
      ModelResponse response = delegate.converse(request);
      metrics.bedrockCall(request.workflow(), mode, "success", elapsedSince(startedAt));
      metrics.tokens(request.workflow(), response.modelId(), response.usage());
      return response;
    } catch (BedrockGatewayException e) {
      metrics.bedrockCall(
          request.workflow(),
          mode,
          e.kind().name().toLowerCase(Locale.ROOT),
          elapsedSince(startedAt));
      metrics.bedrockError(request.workflow(), e.kind());
      throw e;
    }
  }

  private static Duration elapsedSince(long startedAtNanos) {
    return Duration.ofNanos(System.nanoTime() - startedAtNanos);
  }
}
