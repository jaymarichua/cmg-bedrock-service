package com.cmg.bedrock.adapter.out.bedrock;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration of the Bedrock gateway, bound from {@code cmg.bedrock.*}.
 *
 * @param mode {@code MOCK} needs no AWS access; {@code LIVE} calls Amazon Bedrock
 * @param region AWS region of the Bedrock Runtime endpoint (live mode)
 * @param modelId model ID, inference profile ID or ARN passed to the Converse API (live mode)
 * @param endpointOverride optional endpoint URL, for example a VPC interface endpoint
 */
@Validated
@ConfigurationProperties("cmg.bedrock")
public record BedrockProperties(
    @NotNull @DefaultValue("mock") Mode mode,
    @NotBlank @DefaultValue("us-east-1") String region,
    @NotBlank @DefaultValue("amazon.nova-lite-v1:0") String modelId,
    String endpointOverride,
    @Valid @DefaultValue Guardrail guardrail,
    @Valid @DefaultValue Resilience resilience,
    @Valid @DefaultValue Mock mock) {

  /** How the gateway reaches a model. */
  public enum Mode {
    MOCK,
    LIVE
  }

  /** Failure injected by the mock gateway. */
  public enum FailureType {
    THROTTLING,
    TIMEOUT,
    UNAVAILABLE,
    MALFORMED_OUTPUT
  }

  public boolean hasEndpointOverride() {
    return StringUtils.hasText(endpointOverride);
  }

  /**
   * Optional Amazon Bedrock Guardrail applied server-side to every Converse call.
   *
   * @param id guardrail identifier or ARN; blank disables the guardrail
   * @param version guardrail version, for example {@code 1} or {@code DRAFT}
   */
  public record Guardrail(String id, @DefaultValue("DRAFT") String version) {

    public boolean enabled() {
      return StringUtils.hasText(id);
    }
  }

  /**
   * Timeouts, retry budget and circuit breaker applied to every model call, in both modes.
   *
   * @param timeout upper bound for one call attempt
   * @param connectTimeout upper bound for establishing a connection (live mode)
   * @param maxAttempts total attempts per request, including the first
   * @param initialBackoff delay before the first retry; grows exponentially with jitter
   * @param maxBackoff cap on the delay between retries
   */
  public record Resilience(
      @NotNull @DurationMin(millis = 1) @DefaultValue("10s") Duration timeout,
      @NotNull @DurationMin(millis = 1) @DefaultValue("2s") Duration connectTimeout,
      @Min(1) @Max(5) @DefaultValue("3") int maxAttempts,
      @NotNull @DurationMin(millis = 1) @DefaultValue("200ms") Duration initialBackoff,
      @NotNull @DurationMin(millis = 1) @DefaultValue("2s") Duration maxBackoff,
      @Valid @DefaultValue CircuitBreaker circuitBreaker) {}

  /**
   * Count-based circuit breaker settings.
   *
   * @param failureRateThreshold percentage of failed calls in the window that opens the circuit
   * @param slidingWindowSize number of most recent calls evaluated
   * @param minimumCalls calls required in the window before the failure rate is evaluated
   * @param openDuration how long the circuit stays open before probing again
   * @param halfOpenCalls probe calls permitted while half-open
   */
  public record CircuitBreaker(
      @DecimalMin("1") @DecimalMax("100") @DefaultValue("50") float failureRateThreshold,
      @Min(1) @DefaultValue("20") int slidingWindowSize,
      @Min(1) @DefaultValue("10") int minimumCalls,
      @NotNull @DurationMin(millis = 1) @DefaultValue("30s") Duration openDuration,
      @Min(1) @DefaultValue("3") int halfOpenCalls) {}

  /**
   * Behaviour of the mock gateway, used to rehearse latency and failure scenarios.
   *
   * @param latency simulated latency per call; a value at or above {@link Resilience#timeout()}
   *     makes every call time out
   * @param failureRate fraction in [0, 1] of calls that fail with {@code failureType}; failures are
   *     spread evenly and deterministically over the call sequence
   */
  public record Mock(
      @NotNull @DurationMin @DefaultValue("25ms") Duration latency,
      @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.0") double failureRate,
      @NotNull @DefaultValue("THROTTLING") FailureType failureType) {}
}
