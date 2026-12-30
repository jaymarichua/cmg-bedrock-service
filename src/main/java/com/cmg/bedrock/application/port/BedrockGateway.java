package com.cmg.bedrock.application.port;

/**
 * Outbound port to a foundation model hosted on Amazon Bedrock.
 *
 * <p>Implementations must be thread-safe and must signal every failure as a {@link
 * BedrockGatewayException}; no provider-specific exception may cross this boundary.
 */
public interface BedrockGateway {

  /**
   * Sends a single-turn request to the model and returns its text completion.
   *
   * @throws BedrockGatewayException if the model could not be invoked or declined to answer
   */
  ModelResponse converse(ModelRequest request);
}
