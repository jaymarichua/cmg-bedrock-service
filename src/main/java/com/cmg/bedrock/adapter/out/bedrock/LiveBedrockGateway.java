package com.cmg.bedrock.adapter.out.bedrock;

import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.application.port.TokenUsage;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.AccessDeniedException;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.GuardrailConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.InferenceConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.ModelErrorException;
import software.amazon.awssdk.services.bedrockruntime.model.ModelNotReadyException;
import software.amazon.awssdk.services.bedrockruntime.model.ModelTimeoutException;
import software.amazon.awssdk.services.bedrockruntime.model.ResourceNotFoundException;
import software.amazon.awssdk.services.bedrockruntime.model.ServiceQuotaExceededException;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ThrottlingException;
import software.amazon.awssdk.services.bedrockruntime.model.ValidationException;

/**
 * Calls a foundation model through the Amazon Bedrock Converse API using the AWS SDK for Java v2.
 *
 * <p>Timeouts are enforced by the injected client (see {@link BedrockGatewayConfiguration}); this
 * class maps the provider-neutral request to a Converse call and translates every SDK failure into
 * a {@link BedrockGatewayException}. Retries and circuit breaking are applied by {@link
 * ResilientBedrockGateway}, not here.
 */
public final class LiveBedrockGateway implements BedrockGateway {

  private static final Logger log = LoggerFactory.getLogger(LiveBedrockGateway.class);

  private final BedrockRuntimeClient client;
  private final String modelId;
  private final BedrockProperties.Guardrail guardrail;

  public LiveBedrockGateway(BedrockRuntimeClient client, BedrockProperties properties) {
    this.client = client;
    this.modelId = properties.modelId();
    this.guardrail = properties.guardrail();
  }

  @Override
  public ModelResponse converse(ModelRequest request) {
    ConverseResponse response;
    try {
      response = client.converse(toConverseRequest(request));
    } catch (SdkException e) {
      throw translate(e);
    }

    StopReason stopReason = response.stopReason();
    if (stopReason == StopReason.GUARDRAIL_INTERVENED
        || stopReason == StopReason.CONTENT_FILTERED) {
      throw new BedrockGatewayException(
          FailureKind.CONTENT_BLOCKED, "Bedrock blocked the exchange: " + stopReason);
    }

    String text =
        Optional.ofNullable(response.output())
            .map(ConverseOutput::message)
            .map(Message::content)
            .orElse(List.of())
            .stream()
            .map(ContentBlock::text)
            .filter(Objects::nonNull)
            .collect(Collectors.joining());
    return new ModelResponse(text, modelId, toUsage(response));
  }

  private ConverseRequest toConverseRequest(ModelRequest request) {
    ConverseRequest.Builder builder =
        ConverseRequest.builder()
            .modelId(modelId)
            .system(SystemContentBlock.fromText(request.systemPrompt()))
            .messages(
                Message.builder()
                    .role(ConversationRole.USER)
                    .content(ContentBlock.fromText(request.userPrompt()))
                    .build())
            .inferenceConfig(
                InferenceConfiguration.builder()
                    .maxTokens(request.maxOutputTokens())
                    .temperature((float) request.temperature())
                    .build());
    if (guardrail.enabled()) {
      builder.guardrailConfig(
          GuardrailConfiguration.builder()
              .guardrailIdentifier(guardrail.id())
              .guardrailVersion(guardrail.version())
              .build());
    }
    return builder.build();
  }

  private static TokenUsage toUsage(ConverseResponse response) {
    if (response.usage() == null) {
      return new TokenUsage(0, 0);
    }
    return new TokenUsage(
        Objects.requireNonNullElse(response.usage().inputTokens(), 0),
        Objects.requireNonNullElse(response.usage().outputTokens(), 0));
  }

  /**
   * Maps an SDK failure to a provider-neutral one. The message carries the exception type, HTTP
   * status and AWS request ID for correlation with CloudTrail; the provider's own message stays on
   * the cause and is logged at debug level only, because it can echo request fragments.
   */
  static BedrockGatewayException translate(SdkException failure) {
    FailureKind kind =
        switch (failure) {
          case ThrottlingException e -> FailureKind.THROTTLED;
          case ServiceQuotaExceededException e -> FailureKind.THROTTLED;
          case ModelTimeoutException e -> FailureKind.TIMEOUT;
          case ApiCallTimeoutException e -> FailureKind.TIMEOUT;
          case ApiCallAttemptTimeoutException e -> FailureKind.TIMEOUT;
          case AccessDeniedException e -> FailureKind.ACCESS_DENIED;
          case ValidationException e -> FailureKind.INVALID_REQUEST;
          case ResourceNotFoundException e -> FailureKind.INVALID_REQUEST;
          // Model-side faults arrive with 4xx status codes but are not the caller's fault.
          case ModelErrorException e -> FailureKind.UNAVAILABLE;
          case ModelNotReadyException e -> FailureKind.UNAVAILABLE;
          case SdkServiceException e when e.isThrottlingException() -> FailureKind.THROTTLED;
          case SdkServiceException e when e.statusCode() == 401 || e.statusCode() == 403 ->
              FailureKind.ACCESS_DENIED;
          case SdkServiceException e when e.statusCode() >= 400 && e.statusCode() < 500 ->
              FailureKind.INVALID_REQUEST;
          default -> FailureKind.UNAVAILABLE;
        };

    String detail =
        failure instanceof SdkServiceException service
            ? "%s (HTTP %d, request ID %s)"
                .formatted(
                    failure.getClass().getSimpleName(), service.statusCode(), service.requestId())
            : failure.getClass().getSimpleName();
    log.debug("Bedrock call failed", failure);
    return new BedrockGatewayException(kind, "Bedrock call failed: " + detail, failure);
  }
}
