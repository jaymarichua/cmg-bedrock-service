package com.cmg.bedrock.adapter.out.bedrock;

import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.port.BedrockGateway;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClientBuilder;

/**
 * Wires the Bedrock gateway for the configured mode.
 *
 * <p>Exactly one of the mode-specific delegates exists at runtime. The application always receives
 * the {@link ResilientBedrockGateway} decorator, so retry, circuit-breaker and metric behaviour is
 * identical in mock and live mode.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BedrockProperties.class)
public class BedrockGatewayConfiguration {

  private static final Logger log = LoggerFactory.getLogger(BedrockGatewayConfiguration.class);

  private static final int MAX_CONNECTIONS = 50;

  @Bean
  CircuitBreaker bedrockCircuitBreaker(BedrockProperties properties, MeterRegistry meterRegistry) {
    CircuitBreakerRegistry registry =
        CircuitBreakerRegistry.of(
            ResilientBedrockGateway.circuitBreakerConfig(properties.resilience().circuitBreaker()));
    TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
    CircuitBreaker circuitBreaker =
        registry.circuitBreaker(ResilientBedrockGateway.CIRCUIT_BREAKER_NAME);
    circuitBreaker
        .getEventPublisher()
        .onStateTransition(event ->
            log.atWarn()
                .addKeyValue("from", event.getStateTransition().getFromState().name())
                .addKeyValue("to", event.getStateTransition().getToState().name())
                .log("Bedrock circuit breaker changed state"));
    return circuitBreaker;
  }

  @Bean
  BedrockGateway bedrockGateway(
      BedrockGatewayDelegate delegate,
      CircuitBreaker bedrockCircuitBreaker,
      BedrockProperties properties,
      AiMetrics metrics) {
    log.atInfo()
        .addKeyValue("mode", properties.mode().name())
        .addKeyValue("modelId", delegate.modelId())
        .log("Bedrock gateway initialised");
    return new ResilientBedrockGateway(
        delegate.gateway(),
        bedrockCircuitBreaker,
        properties.resilience(),
        metrics,
        properties.mode());
  }

  /** The undecorated gateway for the active mode and the model identifier it reports. */
  record BedrockGatewayDelegate(BedrockGateway gateway, String modelId) {}

  /** Default mode: no AWS dependency is touched and no credentials are needed. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnProperty(name = "cmg.bedrock.mode", havingValue = "mock", matchIfMissing = true)
  static class MockMode {

    @Bean
    BedrockGatewayDelegate mockBedrockGateway(BedrockProperties properties) {
      return new BedrockGatewayDelegate(
          new MockBedrockGateway(properties.mock(), properties.resilience().timeout()),
          MockBedrockGateway.MODEL_ID);
    }
  }

  /** Live mode: calls Amazon Bedrock with credentials from the default AWS provider chain. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnProperty(name = "cmg.bedrock.mode", havingValue = "live")
  static class LiveMode {

    /**
     * Builds the Bedrock Runtime client. Every network interaction is bounded: connection
     * establishment, socket reads and the overall API call each have an explicit timeout, and the
     * SDK's built-in retries are switched off in favour of the single retry budget in {@link
     * ResilientBedrockGateway}. No AWS call is made at start-up.
     */
    @Bean(destroyMethod = "close")
    BedrockRuntimeClient bedrockRuntimeClient(BedrockProperties properties) {
      BedrockProperties.Resilience resilience = properties.resilience();
      BedrockRuntimeClientBuilder builder =
          BedrockRuntimeClient.builder()
              .region(Region.of(properties.region()))
              .httpClientBuilder(
                  Apache5HttpClient.builder()
                      .connectionTimeout(resilience.connectTimeout())
                      .socketTimeout(resilience.timeout())
                      .maxConnections(MAX_CONNECTIONS))
              .overrideConfiguration(override ->
                  override
                      .apiCallTimeout(resilience.timeout())
                      .apiCallAttemptTimeout(resilience.timeout())
                      .retryStrategy(AwsRetryStrategy.doNotRetry()));
      if (properties.hasEndpointOverride()) {
        builder.endpointOverride(URI.create(properties.endpointOverride()));
      }
      return builder.build();
    }

    @Bean
    BedrockGatewayDelegate liveBedrockGateway(
        BedrockRuntimeClient client, BedrockProperties properties) {
      return new BedrockGatewayDelegate(
          new LiveBedrockGateway(client, properties), properties.modelId());
    }
  }
}
