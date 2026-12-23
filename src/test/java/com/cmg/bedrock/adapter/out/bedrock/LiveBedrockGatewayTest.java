package com.cmg.bedrock.adapter.out.bedrock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.domain.Workflow;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.AccessDeniedException;
import software.amazon.awssdk.services.bedrockruntime.model.BedrockRuntimeException;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.InternalServerException;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.ModelErrorException;
import software.amazon.awssdk.services.bedrockruntime.model.ModelNotReadyException;
import software.amazon.awssdk.services.bedrockruntime.model.ModelTimeoutException;
import software.amazon.awssdk.services.bedrockruntime.model.ResourceNotFoundException;
import software.amazon.awssdk.services.bedrockruntime.model.ServiceQuotaExceededException;
import software.amazon.awssdk.services.bedrockruntime.model.ServiceUnavailableException;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.ThrottlingException;
import software.amazon.awssdk.services.bedrockruntime.model.TokenUsage;
import software.amazon.awssdk.services.bedrockruntime.model.ValidationException;

class LiveBedrockGatewayTest {

  private static final String MODEL_ID = "anthropic.test-model-v1:0";
  private static final ModelRequest REQUEST =
      new ModelRequest(Workflow.COMMENTARY_SUMMARY, "system rules", "user prompt", 640, 0.25);

  @Test
  void mapsTheRequestOntoTheConverseApi() {
    FakeBedrockClient client = FakeBedrockClient.returning(response("{}", StopReason.END_TURN));

    gateway(client, noGuardrail()).converse(REQUEST);

    ConverseRequest sent = client.lastRequest;
    assertThat(sent.modelId()).isEqualTo(MODEL_ID);
    assertThat(sent.system())
        .singleElement()
        .satisfies(s -> assertThat(s.text()).isEqualTo("system rules"));
    assertThat(sent.messages())
        .singleElement()
        .satisfies(message -> {
          assertThat(message.role()).isEqualTo(ConversationRole.USER);
          assertThat(message.content())
              .singleElement()
              .satisfies(block -> assertThat(block.text()).isEqualTo("user prompt"));
        });
    assertThat(sent.inferenceConfig().maxTokens()).isEqualTo(640);
    assertThat(sent.inferenceConfig().temperature()).isEqualTo(0.25f);
    assertThat(sent.guardrailConfig()).isNull();
  }

  @Test
  void attachesTheConfiguredBedrockGuardrail() {
    FakeBedrockClient client = FakeBedrockClient.returning(response("{}", StopReason.END_TURN));

    gateway(client, new BedrockProperties.Guardrail("gr-abc123", "7")).converse(REQUEST);

    assertThat(client.lastRequest.guardrailConfig().guardrailIdentifier()).isEqualTo("gr-abc123");
    assertThat(client.lastRequest.guardrailConfig().guardrailVersion()).isEqualTo("7");
  }

  @Test
  void joinsTextBlocksAndReportsTokenUsage() {
    ConverseResponse response =
        ConverseResponse.builder()
            .output(
                ConverseOutput.builder()
                    .message(
                        Message.builder()
                            .role(ConversationRole.ASSISTANT)
                            .content(
                                ContentBlock.fromText("{\"headline\":"),
                                ContentBlock.fromText(" \"ok\"}"))
                            .build())
                    .build())
            .stopReason(StopReason.END_TURN)
            .usage(TokenUsage.builder().inputTokens(321).outputTokens(45).totalTokens(366).build())
            .build();

    ModelResponse result =
        gateway(FakeBedrockClient.returning(response), noGuardrail()).converse(REQUEST);

    assertThat(result.text()).isEqualTo("{\"headline\": \"ok\"}");
    assertThat(result.modelId()).isEqualTo(MODEL_ID);
    assertThat(result.usage().inputTokens()).isEqualTo(321);
    assertThat(result.usage().outputTokens()).isEqualTo(45);
  }

  @Test
  void toleratesAResponseWithoutOutputOrUsage() {
    ConverseResponse empty = ConverseResponse.builder().stopReason(StopReason.MAX_TOKENS).build();

    ModelResponse result =
        gateway(FakeBedrockClient.returning(empty), noGuardrail()).converse(REQUEST);

    assertThat(result.text()).isEmpty();
    assertThat(result.usage().totalTokens()).isZero();
  }

  @ParameterizedTest
  @MethodSource("blockingStopReasons")
  void reportsBlockedContentWhenBedrockIntervenes(StopReason stopReason) {
    FakeBedrockClient client = FakeBedrockClient.returning(response("blocked", stopReason));

    assertThatThrownBy(() -> gateway(client, noGuardrail()).converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.CONTENT_BLOCKED));
  }

  static Stream<StopReason> blockingStopReasons() {
    return Stream.of(StopReason.GUARDRAIL_INTERVENED, StopReason.CONTENT_FILTERED);
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @MethodSource("sdkFailures")
  void translatesSdkFailures(String name, FailureKind expectedKind, SdkException failure) {
    FakeBedrockClient client = FakeBedrockClient.throwing(failure);

    assertThatThrownBy(() -> gateway(client, noGuardrail()).converse(REQUEST))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> {
              assertThat(e.kind()).isEqualTo(expectedKind);
              assertThat(e.getCause()).isSameAs(failure);
              assertThat(e.getMessage()).startsWith("Bedrock call failed: ");
            });
  }

  static Stream<Arguments> sdkFailures() {
    return Stream.of(
        failure(FailureKind.THROTTLED, ThrottlingException.builder().statusCode(429).build()),
        failure(
            FailureKind.THROTTLED, ServiceQuotaExceededException.builder().statusCode(400).build()),
        failure(FailureKind.TIMEOUT, ModelTimeoutException.builder().statusCode(408).build()),
        failure(FailureKind.TIMEOUT, ApiCallTimeoutException.create(10_000)),
        failure(FailureKind.TIMEOUT, ApiCallAttemptTimeoutException.create(10_000)),
        failure(FailureKind.ACCESS_DENIED, AccessDeniedException.builder().statusCode(403).build()),
        failure(FailureKind.INVALID_REQUEST, ValidationException.builder().statusCode(400).build()),
        failure(
            FailureKind.INVALID_REQUEST,
            ResourceNotFoundException.builder().statusCode(404).build()),
        failure(FailureKind.UNAVAILABLE, InternalServerException.builder().statusCode(500).build()),
        failure(
            FailureKind.UNAVAILABLE, ServiceUnavailableException.builder().statusCode(503).build()),
        failure(FailureKind.UNAVAILABLE, ModelNotReadyException.builder().statusCode(429).build()),
        failure(FailureKind.UNAVAILABLE, ModelErrorException.builder().statusCode(424).build()),
        failure(FailureKind.UNAVAILABLE, SdkClientException.create("connection reset")),
        Arguments.of(
            "unmodelled 403",
            FailureKind.ACCESS_DENIED,
            BedrockRuntimeException.builder().statusCode(403).build()),
        Arguments.of(
            "unmodelled 4xx",
            FailureKind.INVALID_REQUEST,
            BedrockRuntimeException.builder().statusCode(409).build()),
        Arguments.of(
            "unmodelled 5xx",
            FailureKind.UNAVAILABLE,
            BedrockRuntimeException.builder().statusCode(502).build()));
  }

  @Test
  void keepsTheProviderMessageOutOfTheGatewayMessage() {
    SdkException failure =
        ValidationException.builder()
            .statusCode(400)
            .requestId("req-123")
            .message("Malformed input: <prompt fragment echoed by the service>")
            .build();

    assertThatThrownBy(
            () -> gateway(FakeBedrockClient.throwing(failure), noGuardrail()).converse(REQUEST))
        .hasMessage("Bedrock call failed: ValidationException (HTTP 400, request ID req-123)");
  }

  private static Arguments failure(FailureKind kind, SdkException failure) {
    return Arguments.of(failure.getClass().getSimpleName(), kind, failure);
  }

  private static LiveBedrockGateway gateway(
      BedrockRuntimeClient client, BedrockProperties.Guardrail guardrail) {
    BedrockProperties properties =
        new BedrockProperties(
            BedrockProperties.Mode.LIVE, "eu-west-2", MODEL_ID, null, guardrail, null, null);
    return new LiveBedrockGateway(client, properties);
  }

  private static BedrockProperties.Guardrail noGuardrail() {
    return new BedrockProperties.Guardrail("", "DRAFT");
  }

  private static ConverseResponse response(String text, StopReason stopReason) {
    return ConverseResponse.builder()
        .output(
            ConverseOutput.builder()
                .message(
                    Message.builder()
                        .role(ConversationRole.ASSISTANT)
                        .content(ContentBlock.fromText(text))
                        .build())
                .build())
        .stopReason(stopReason)
        .usage(TokenUsage.builder().inputTokens(10).outputTokens(5).totalTokens(15).build())
        .build();
  }

  /** Minimal hand-written client: only the Converse operation is implemented. */
  private static final class FakeBedrockClient implements BedrockRuntimeClient {

    private final Function<ConverseRequest, ConverseResponse> behaviour;
    private ConverseRequest lastRequest;

    private FakeBedrockClient(Function<ConverseRequest, ConverseResponse> behaviour) {
      this.behaviour = behaviour;
    }

    static FakeBedrockClient returning(ConverseResponse response) {
      return new FakeBedrockClient(request -> response);
    }

    static FakeBedrockClient throwing(SdkException failure) {
      return new FakeBedrockClient(request -> {
        throw failure;
      });
    }

    @Override
    public ConverseResponse converse(ConverseRequest request) {
      lastRequest = request;
      return behaviour.apply(request);
    }

    @Override
    public String serviceName() {
      return SERVICE_NAME;
    }

    @Override
    public void close() {
      // Nothing to release.
    }
  }
}
