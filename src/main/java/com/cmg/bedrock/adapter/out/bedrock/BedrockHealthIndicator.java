package com.cmg.bedrock.adapter.out.bedrock;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Reports the Bedrock gateway mode and circuit breaker state under {@code /actuator/health}.
 *
 * <p>The indicator never calls Bedrock and always reports {@code UP}: when the model is unreachable
 * the service still answers with deterministic fallbacks, so an open circuit must not take
 * instances out of rotation. Alert on the circuit state and fallback metrics instead.
 */
@Component("bedrock")
public final class BedrockHealthIndicator implements HealthIndicator {

  private final BedrockProperties properties;
  private final CircuitBreaker circuitBreaker;

  public BedrockHealthIndicator(BedrockProperties properties, CircuitBreaker circuitBreaker) {
    this.properties = properties;
    this.circuitBreaker = circuitBreaker;
  }

  @Override
  public Health health() {
    return Health.up()
        .withDetail("mode", properties.mode().name())
        .withDetail("circuitBreaker", circuitBreaker.getState().name())
        .build();
  }
}
