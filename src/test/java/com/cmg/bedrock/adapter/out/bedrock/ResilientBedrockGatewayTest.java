package com.cmg.bedrock.adapter.out.bedrock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.application.port.TokenUsage;
import com.cmg.bedrock.domain.Workflow;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResilientBedrockGatewayTest {

  private static final ModelRequest REQUEST =
      new ModelRequest(Workflow.MARKET_EVENT_TRIAGE, "system", "user", 256, 0.0);
  private static final ModelResponse RESPONSE =
      new ModelResponse("{}", "stub-model", new TokenUsage(100, 20));

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final ScriptedGateway delegate = new ScriptedGateway();
  private final BedrockProperties.CircuitBreaker breakerSettings =
      new BedrockProperties.CircuitBreaker(50, 4, 4, Duration.ofMinutes(5), 1);
  private final CircuitBreaker circuitBreaker =
      CircuitBreaker.of("test", ResilientBedrockGateway.circuitBreakerConfig(breakerSettings));
  private final ResilientBedrockGateway gateway = gateway(3);

  @Test
  void returnsTheResponseAndRecordsLatencyAndTokens() {
    delegate.willSucceed();

    assertThat(gateway.converse(REQUEST)).isEqualTo(RESPONSE);

    assertThat(delegate.calls).isEqualTo(1);
    assertThat(callCount("success")).isEqualTo(1);
    assertThat(tokens("input")).isEqualTo(100);
    assertThat(tokens("output")).isEqualTo(20);
    assertThat(registry.find(AiMetrics.BEDROCK_RETRIES).counter()).isNull();
  }

  @Test
  void retriesTransientFailuresUntilTheCallSucceeds() {
    delegate.willFail(FailureKind.THROTTLED).willFail(FailureKind.TIMEOUT).willSucceed();

    assertThat(gateway.converse(REQUEST)).isEqualTo(RESPONSE);

    assertThat(delegate.calls).isEqualTo(3);
    assertThat(registry.get(AiMetrics.BEDROCK_RETRIES).counter().count()).isEqualTo(2);
    assertThat(errorCount("throttled")).isEqualTo(1);
    assertThat(errorCount("timeout")).isEqualTo(1);
    assertThat(callCount("throttled")).isEqualTo(1);
    assertThat(callCount("success")).isEqualTo(1);
  }

  @Test
  void stopsAfterTheRetryBudgetIsSpentAndSurfacesTheLastFailure() {
    delegate
        .willFail(FailureKind.UNAVAILABLE)
        .willFail(FailureKind.UNAVAILABLE)
        .willFail(FailureKind.THROTTLED)
        .willSucceed();

    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.THROTTLED));
    assertThat(delegate.calls).isEqualTo(3);
  }

  @Test
  void aSingleAttemptBudgetDisablesRetries() {
    ResilientBedrockGateway noRetries = gateway(1);
    delegate.willFail(FailureKind.THROTTLED).willSucceed();

    assertThatThrownBy(() -> noRetries.converse(REQUEST))
        .isInstanceOf(BedrockGatewayException.class);
    assertThat(delegate.calls).isEqualTo(1);
  }

  @Test
  void doesNotRetryFailuresThatARetryCannotFix() {
    for (FailureKind kind :
        List.of(
            FailureKind.ACCESS_DENIED, FailureKind.INVALID_REQUEST, FailureKind.CONTENT_BLOCKED)) {
      delegate.reset().willFail(kind).willSucceed();

      assertThatThrownBy(() -> gateway.converse(REQUEST))
          .isInstanceOfSatisfying(
              BedrockGatewayException.class, e -> assertThat(e.kind()).isEqualTo(kind));
      assertThat(delegate.calls).as("calls for %s", kind).isEqualTo(1);
    }
  }

  @Test
  void opensTheCircuitAfterRepeatedFailuresAndThenFailsFastWithoutCallingBedrock() {
    delegate.alwaysFail(FailureKind.UNAVAILABLE);

    // Two requests of up to three attempts each: the fourth failed attempt opens the circuit.
    assertThatThrownBy(() -> gateway.converse(REQUEST)).isInstanceOf(BedrockGatewayException.class);
    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.CIRCUIT_OPEN));
    assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    int callsWhenOpened = delegate.calls;
    assertThat(callsWhenOpened).isEqualTo(4);

    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> {
              assertThat(e.kind()).isEqualTo(FailureKind.CIRCUIT_OPEN);
              assertThat(e.kind().retryable()).isFalse();
            });
    assertThat(delegate.calls).isEqualTo(callsWhenOpened);
    assertThat(errorCount("circuit_open")).isEqualTo(2);
  }

  @Test
  void closesTheCircuitAgainWhenAProbeCallSucceeds() {
    delegate.alwaysFail(FailureKind.UNAVAILABLE);
    assertThatThrownBy(() -> gateway.converse(REQUEST)).isInstanceOf(BedrockGatewayException.class);
    assertThatThrownBy(() -> gateway.converse(REQUEST)).isInstanceOf(BedrockGatewayException.class);
    assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

    circuitBreaker.transitionToHalfOpenState();
    delegate.reset().willSucceed();

    assertThat(gateway.converse(REQUEST)).isEqualTo(RESPONSE);
    assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
  }

  @Test
  void reopensTheCircuitWhenAProbeCallFails() {
    circuitBreaker.transitionToOpenState();
    circuitBreaker.transitionToHalfOpenState();
    delegate.alwaysFail(FailureKind.TIMEOUT);

    assertThatThrownBy(() -> gateway.converse(REQUEST)).isInstanceOf(BedrockGatewayException.class);

    assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    assertThat(delegate.calls).isEqualTo(1);
  }

  @Test
  void rejectedRequestsDoNotOpenTheCircuit() {
    delegate.alwaysFail(FailureKind.INVALID_REQUEST);

    for (int i = 0; i < 10; i++) {
      assertThatThrownBy(() -> gateway.converse(REQUEST))
          .isInstanceOfSatisfying(
              BedrockGatewayException.class,
              e -> assertThat(e.kind()).isEqualTo(FailureKind.INVALID_REQUEST));
    }

    assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    assertThat(delegate.calls).isEqualTo(10);
  }

  private ResilientBedrockGateway gateway(int maxAttempts) {
    BedrockProperties.Resilience settings =
        new BedrockProperties.Resilience(
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            maxAttempts,
            Duration.ofMillis(1),
            Duration.ofMillis(2),
            breakerSettings);
    return new ResilientBedrockGateway(
        delegate, circuitBreaker, settings, new AiMetrics(registry), BedrockProperties.Mode.MOCK);
  }

  private long callCount(String outcome) {
    return registry
        .get(AiMetrics.BEDROCK_CALL_DURATION)
        .tags("workflow", "market-event-triage", "mode", "mock", "outcome", outcome)
        .timer()
        .count();
  }

  private double errorCount(String kind) {
    return registry.get(AiMetrics.BEDROCK_ERRORS).tags("kind", kind).counter().count();
  }

  private double tokens(String type) {
    return registry
        .get(AiMetrics.BEDROCK_TOKENS)
        .tags("type", type, "model", "stub-model")
        .counter()
        .count();
  }

  /** A gateway that plays back a script of outcomes, then repeats a default outcome. */
  private static final class ScriptedGateway implements BedrockGateway {

    private final Deque<FailureKind> failures = new ArrayDeque<>();
    private final Deque<Boolean> script = new ArrayDeque<>();
    private FailureKind alwaysFailWith;
    private int calls;

    ScriptedGateway willSucceed() {
      script.add(true);
      return this;
    }

    ScriptedGateway willFail(FailureKind kind) {
      script.add(false);
      failures.add(kind);
      return this;
    }

    void alwaysFail(FailureKind kind) {
      alwaysFailWith = kind;
    }

    ScriptedGateway reset() {
      script.clear();
      failures.clear();
      alwaysFailWith = null;
      calls = 0;
      return this;
    }

    @Override
    public ModelResponse converse(ModelRequest request) {
      calls++;
      if (alwaysFailWith != null) {
        throw new BedrockGatewayException(alwaysFailWith, "scripted failure");
      }
      Boolean succeeds = script.poll();
      if (succeeds == null || succeeds) {
        return RESPONSE;
      }
      throw new BedrockGatewayException(failures.remove(), "scripted failure");
    }
  }
}
