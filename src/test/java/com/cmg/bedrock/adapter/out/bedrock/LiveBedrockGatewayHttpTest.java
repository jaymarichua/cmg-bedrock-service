package com.cmg.bedrock.adapter.out.bedrock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.domain.Workflow;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

/**
 * Exercises live mode end to end against a local HTTP stand-in for the Bedrock Runtime endpoint:
 * the real AWS SDK client, request signing, JSON protocol, timeouts and error mapping are all in
 * play, but no AWS account is involved.
 */
class LiveBedrockGatewayHttpTest {

  private static final String MODEL_ID = "amazon.nova-lite-v1:0";
  private static final ModelRequest REQUEST =
      new ModelRequest(Workflow.MARKET_EVENT_TRIAGE, "system rules", "user prompt", 256, 0.0);
  private static final String SUCCESS_BODY =
      """
      {"output": {"message": {"role": "assistant", "content": [{"text": "{\\"ok\\": true}"}]}},
       "stopReason": "end_turn",
       "usage": {"inputTokens": 42, "outputTokens": 7, "totalTokens": 49},
       "metrics": {"latencyMs": 12}}\
      """;

  private final List<StubResponse> script = new CopyOnWriteArrayList<>();
  private final ConcurrentLinkedQueue<RecordedRequest> received = new ConcurrentLinkedQueue<>();
  private final List<AutoCloseable> resources = new ArrayList<>();
  private HttpServer server;

  @BeforeAll
  static void provideDummyCredentials() {
    // Picked up by the SDK's default credentials chain; the stub never verifies the signature.
    System.setProperty("aws.accessKeyId", "AKIDTESTONLY00000000");
    System.setProperty("aws.secretAccessKey", "test-only-secret-access-key-not-a-real-one");
  }

  @AfterAll
  static void clearDummyCredentials() {
    System.clearProperty("aws.accessKeyId");
    System.clearProperty("aws.secretAccessKey");
  }

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(
        Executors.newCachedThreadPool(runnable -> {
          Thread thread = new Thread(runnable, "bedrock-stub");
          thread.setDaemon(true);
          return thread;
        }));
    server.createContext("/", this::handle);
    server.start();
  }

  @AfterEach
  void stopServer() throws Exception {
    for (AutoCloseable resource : resources) {
      resource.close();
    }
    server.stop(0);
  }

  @Test
  void callsTheConverseEndpointAndMapsTheResponse() {
    script.add(new StubResponse(200, null, SUCCESS_BODY, Duration.ZERO));

    ModelResponse response = liveGateway(Duration.ofSeconds(5)).converse(REQUEST);

    assertThat(response.text()).isEqualTo("{\"ok\": true}");
    assertThat(response.modelId()).isEqualTo(MODEL_ID);
    assertThat(response.usage().inputTokens()).isEqualTo(42);
    assertThat(response.usage().outputTokens()).isEqualTo(7);

    RecordedRequest request = received.element();
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.path()).isEqualTo("/model/amazon.nova-lite-v1%3A0/converse");
    assertThat(request.authorization()).startsWith("AWS4-HMAC-SHA256 Credential=AKIDTESTONLY");
    assertThat(request.body())
        .contains("\"system\":[{\"text\":\"system rules\"}]")
        .contains("\"role\":\"user\"")
        .contains("\"text\":\"user prompt\"")
        .contains("\"maxTokens\":256");
  }

  @Test
  void mapsThrottlingAndMakesExactlyOneHttpAttempt() {
    script.add(
        new StubResponse(
            429, "ThrottlingException", "{\"message\": \"Too many requests\"}", Duration.ZERO));

    assertThatThrownBy(() -> liveGateway(Duration.ofSeconds(5)).converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.THROTTLED));
    assertThat(received).as("the SDK must not retry on its own").hasSize(1);
  }

  @Test
  void mapsAccessDeniedAndServerErrors() {
    script.add(
        new StubResponse(
            403, "AccessDeniedException", "{\"message\": \"Not authorised\"}", Duration.ZERO));
    script.add(
        new StubResponse(500, "InternalServerException", "{\"message\": \"Oops\"}", Duration.ZERO));
    BedrockGateway gateway = liveGateway(Duration.ofSeconds(5));

    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> {
              assertThat(e.kind()).isEqualTo(FailureKind.ACCESS_DENIED);
              assertThat(e.getMessage()).contains("HTTP 403").doesNotContain("Not authorised");
            });
    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.UNAVAILABLE));
    assertThat(received).hasSize(2);
  }

  @Test
  void enforcesTheCallTimeout() {
    script.add(new StubResponse(200, null, SUCCESS_BODY, Duration.ofMillis(1500)));
    BedrockGateway gateway = liveGateway(Duration.ofMillis(300));

    long startedAt = System.nanoTime();
    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.TIMEOUT));
    assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofMillis(1200));
    assertThat(received).hasSize(1);
  }

  @Test
  void reportsAnUnreachableEndpointAsUnavailable() {
    BedrockGateway gateway = liveGateway(Duration.ofSeconds(2));
    server.stop(0);

    assertThatThrownBy(() -> gateway.converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.UNAVAILABLE));
  }

  @Test
  void theResilienceLayerRetriesAThrottledLiveCall() {
    script.add(
        new StubResponse(
            429, "ThrottlingException", "{\"message\": \"Too many requests\"}", Duration.ZERO));
    script.add(new StubResponse(200, null, SUCCESS_BODY, Duration.ZERO));
    BedrockProperties properties = properties(Duration.ofSeconds(5));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    BedrockGateway resilient =
        new ResilientBedrockGateway(
            liveGateway(Duration.ofSeconds(5)),
            CircuitBreaker.of(
                "live-test",
                ResilientBedrockGateway.circuitBreakerConfig(
                    properties.resilience().circuitBreaker())),
            properties.resilience(),
            new AiMetrics(registry),
            BedrockProperties.Mode.LIVE);

    ModelResponse response = resilient.converse(REQUEST);

    assertThat(response.text()).isEqualTo("{\"ok\": true}");
    assertThat(received).hasSize(2);
    assertThat(registry.get(AiMetrics.BEDROCK_RETRIES).counter().count()).isEqualTo(1);
    assertThat(
            registry
                .get(AiMetrics.BEDROCK_CALL_DURATION)
                .tags("mode", "live", "outcome", "success")
                .timer()
                .count())
        .isEqualTo(1);
  }

  private BedrockGateway liveGateway(Duration timeout) {
    BedrockProperties properties = properties(timeout);
    BedrockRuntimeClient client =
        new BedrockGatewayConfiguration.LiveMode().bedrockRuntimeClient(properties);
    resources.add(client);
    return new LiveBedrockGateway(client, properties);
  }

  private BedrockProperties properties(Duration timeout) {
    return new BedrockProperties(
        BedrockProperties.Mode.LIVE,
        "us-east-1",
        MODEL_ID,
        "http://localhost:" + server.getAddress().getPort(),
        new BedrockProperties.Guardrail(null, "DRAFT"),
        new BedrockProperties.Resilience(
            timeout,
            Duration.ofSeconds(1),
            3,
            Duration.ofMillis(1),
            Duration.ofMillis(5),
            new BedrockProperties.CircuitBreaker(50, 20, 10, Duration.ofSeconds(30), 3)),
        new BedrockProperties.Mock(Duration.ZERO, 0.0, BedrockProperties.FailureType.THROTTLING));
  }

  private void handle(HttpExchange exchange) throws IOException {
    received.add(
        new RecordedRequest(
            exchange.getRequestMethod(),
            exchange.getRequestURI().getRawPath(),
            exchange.getRequestHeaders().getFirst("Authorization"),
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    StubResponse response =
        script.isEmpty()
            ? new StubResponse(500, "InternalServerException", "{}", Duration.ZERO)
            : script.remove(0);
    try {
      Thread.sleep(response.delay());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.getResponseHeaders().add("x-amzn-RequestId", "stub-request-id");
    if (response.errorType() != null) {
      exchange.getResponseHeaders().add("x-amzn-ErrorType", response.errorType());
    }
    try (exchange) {
      exchange.sendResponseHeaders(response.status(), body.length);
      exchange.getResponseBody().write(body);
    } catch (IOException e) {
      // The client gave up first, which is exactly what the timeout test provokes.
    }
  }

  private record StubResponse(int status, String errorType, String body, Duration delay) {}

  private record RecordedRequest(String method, String path, String authorization, String body) {}
}
