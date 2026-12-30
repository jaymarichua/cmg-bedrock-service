package com.cmg.bedrock.adapter.out.bedrock;

import static org.assertj.core.api.Assertions.assertThat;

import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.port.BedrockGateway;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

class BedrockGatewayConfigurationTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
          .withUserConfiguration(BedrockGatewayConfiguration.class, BedrockHealthIndicator.class)
          .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
          .withBean(AiMetrics.class);

  @Test
  void defaultsToMockModeWithoutAnyAwsClient() {
    runner.run(context -> {
      assertThat(context).hasNotFailed();
      assertThat(context).hasSingleBean(BedrockGateway.class);
      assertThat(context.getBean(BedrockGateway.class)).isInstanceOf(ResilientBedrockGateway.class);
      assertThat(context).doesNotHaveBean(BedrockRuntimeClient.class);

      BedrockProperties properties = context.getBean(BedrockProperties.class);
      assertThat(properties.mode()).isEqualTo(BedrockProperties.Mode.MOCK);
      assertThat(properties.resilience().timeout()).isEqualTo(Duration.ofSeconds(10));
      assertThat(properties.resilience().maxAttempts()).isEqualTo(3);
      assertThat(properties.mock().failureRate()).isZero();
      assertThat(properties.guardrail().enabled()).isFalse();
      assertThat(properties.hasEndpointOverride()).isFalse();
    });
  }

  @ParameterizedTest
  @ValueSource(strings = {"live", "LIVE"})
  void liveModeCreatesTheSdkClientWithoutCallingAwsAtStartup(String mode) {
    runner
        .withPropertyValues(
            "cmg.bedrock.mode=" + mode,
            "cmg.bedrock.region=eu-west-2",
            "cmg.bedrock.model-id=eu.anthropic.test-model-v1:0",
            "cmg.bedrock.endpoint-override=https://vpce-0123.bedrock-runtime.eu-west-2.vpce.amazonaws.com",
            "cmg.bedrock.guardrail.id=gr-abc123",
            "cmg.bedrock.guardrail.version=3")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(BedrockRuntimeClient.class);
          assertThat(context.getBean(BedrockGateway.class))
              .isInstanceOf(ResilientBedrockGateway.class);

          BedrockProperties properties = context.getBean(BedrockProperties.class);
          assertThat(properties.mode()).isEqualTo(BedrockProperties.Mode.LIVE);
          assertThat(properties.guardrail().enabled()).isTrue();
          assertThat(properties.hasEndpointOverride()).isTrue();
        });
  }

  @Test
  void healthIndicatorReportsModeAndCircuitStateAndStaysUpWhenTheCircuitOpens() {
    runner.run(context -> {
      BedrockHealthIndicator indicator = context.getBean(BedrockHealthIndicator.class);
      CircuitBreaker circuitBreaker = context.getBean(CircuitBreaker.class);

      Health closed = indicator.health();
      assertThat(closed.getStatus()).isEqualTo(Status.UP);
      assertThat(closed.getDetails())
          .containsEntry("mode", "MOCK")
          .containsEntry("circuitBreaker", "CLOSED");

      circuitBreaker.transitionToOpenState();

      Health open = indicator.health();
      assertThat(open.getStatus()).isEqualTo(Status.UP);
      assertThat(open.getDetails()).containsEntry("circuitBreaker", "OPEN");
    });
  }

  @Test
  void publishesCircuitBreakerStateAsAMetric() {
    runner.run(context ->
        assertThat(
                context
                    .getBean(MeterRegistry.class)
                    .get("resilience4j.circuitbreaker.state")
                    .tags("name", "bedrock", "state", "closed")
                    .gauge()
                    .value())
            .isEqualTo(1.0));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "cmg.bedrock.mode=sandbox",
        "cmg.bedrock.region=",
        "cmg.bedrock.model-id=",
        "cmg.bedrock.resilience.timeout=0s",
        "cmg.bedrock.resilience.max-attempts=0",
        "cmg.bedrock.resilience.max-attempts=9",
        "cmg.bedrock.resilience.circuit-breaker.failure-rate-threshold=0",
        "cmg.bedrock.mock.failure-rate=1.5",
        "cmg.bedrock.mock.failure-type=EXPLODE",
        "cmg.bedrock.mock.latency=-5ms"
      })
  void refusesToStartWithInvalidConfiguration(String property) {
    runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
  }
}
