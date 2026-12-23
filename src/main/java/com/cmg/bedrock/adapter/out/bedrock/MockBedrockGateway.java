package com.cmg.bedrock.adapter.out.bedrock;

import com.cmg.bedrock.application.json.StrictJson;
import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.application.port.TokenUsage;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.Urgency;
import com.cmg.bedrock.domain.rules.MarketLexicon;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * In-process stand-in for Amazon Bedrock that needs no AWS account.
 *
 * <p>It behaves like a model from the caller's point of view: it reads the data block of the prompt
 * and returns JSON text that the normal output guardrails must parse and validate. Output is a pure
 * function of the prompt, so tests and demos are reproducible. Latency and failures can be injected
 * through {@link BedrockProperties.Mock} to rehearse timeouts, retries, circuit breaking and
 * fallback without touching AWS.
 */
public final class MockBedrockGateway implements BedrockGateway {

  public static final String MODEL_ID = "cmg-mock-model-v1";

  static final String MALFORMED_OUTPUT =
      "I was unable to complete the JSON object: {\"headline\": ";

  private static final String INPUT_OPEN = "<input>";
  private static final String INPUT_CLOSE = "</input>";
  private static final int CHARS_PER_TOKEN = 4;
  private static final int MAX_DRIVERS = 3;

  private final BedrockProperties.Mock settings;
  private final Duration timeout;
  private final AtomicLong calls = new AtomicLong();

  public MockBedrockGateway(BedrockProperties.Mock settings, Duration timeout) {
    this.settings = settings;
    this.timeout = timeout;
  }

  @Override
  public ModelResponse converse(ModelRequest request) {
    if (settings.latency().compareTo(timeout) >= 0) {
      pause(timeout);
      throw new BedrockGatewayException(
          FailureKind.TIMEOUT,
          "Simulated model call exceeded the %d ms timeout".formatted(timeout.toMillis()));
    }
    pause(settings.latency());

    if (nextCallFails()) {
      switch (settings.failureType()) {
        case THROTTLING ->
            throw new BedrockGatewayException(FailureKind.THROTTLED, "Simulated throttling");
        case TIMEOUT ->
            throw new BedrockGatewayException(FailureKind.TIMEOUT, "Simulated model timeout");
        case UNAVAILABLE ->
            throw new BedrockGatewayException(
                FailureKind.UNAVAILABLE, "Simulated service unavailability");
        case MALFORMED_OUTPUT -> {
          return respond(request, MALFORMED_OUTPUT);
        }
      }
    }
    return respond(request, generate(request));
  }

  /**
   * Spreads failures evenly over the call sequence: call {@code n} fails when the running total of
   * expected failures crosses a whole number. A rate of 0.25 fails every fourth call, 1.0 fails
   * every call, and the pattern is identical on every run.
   */
  private boolean nextCallFails() {
    double rate = settings.failureRate();
    if (rate <= 0) {
      return false;
    }
    long call = calls.getAndIncrement();
    return Math.floor((call + 1) * rate) > Math.floor(call * rate);
  }

  private String generate(ModelRequest request) {
    JsonNode input = readInput(request.userPrompt());
    ObjectNode output =
        switch (request.workflow()) {
          case COMMENTARY_SUMMARY -> summariseCommentary(input);
          case LIMIT_BREACH_EXPLANATION -> explainLimitBreach(input);
          case MARKET_EVENT_TRIAGE -> triageMarketEvent(input);
        };
    return output.toString();
  }

  private JsonNode readInput(String userPrompt) {
    int open = userPrompt.lastIndexOf(INPUT_OPEN);
    int close = userPrompt.lastIndexOf(INPUT_CLOSE);
    if (open < 0 || close < open) {
      throw new BedrockGatewayException(
          FailureKind.INVALID_REQUEST, "Prompt does not contain an <input> block");
    }
    try {
      return StrictJson.parse(userPrompt.substring(open + INPUT_OPEN.length(), close));
    } catch (JsonProcessingException e) {
      throw new BedrockGatewayException(
          FailureKind.INVALID_REQUEST, "Prompt <input> block is not valid JSON", e);
    }
  }

  private ObjectNode summariseCommentary(JsonNode input) {
    List<String> texts =
        stream(input.path("entries")).map(entry -> entry.path("text").asText()).toList();
    int maxKeyPoints = input.path("maxKeyPoints").asInt(5);

    ObjectNode output = JsonNodeFactory.instance.objectNode();
    output.put(
        "headline",
        "%s: %d commentary %s summarised for %s"
            .formatted(
                input.path("desk").asText(),
                texts.size(),
                texts.size() == 1 ? "entry" : "entries",
                input.path("businessDate").asText()));
    ArrayNode keyPoints = output.putArray("keyPoints");
    texts.stream()
        .limit(maxKeyPoints)
        .map(text -> MarketLexicon.firstSentence(text, 300))
        .forEach(keyPoints::add);
    ArrayNode riskFlags = output.putArray("riskFlags");
    MarketLexicon.riskFlags(texts).forEach(riskFlags::add);
    output.put("sentiment", MarketLexicon.sentiment(texts).name());
    ArrayNode instruments = output.putArray("instruments");
    MarketLexicon.instruments(texts).forEach(instruments::add);
    return output;
  }

  private ObjectNode explainLimitBreach(JsonNode input) {
    JsonNode breach = input.path("breach");
    JsonNode assessment = input.path("assessment");
    boolean escalate = assessment.path("escalationRequired").asBoolean();

    List<JsonNode> contributors = new ArrayList<>();
    breach.path("contributors").forEach(contributors::add);
    contributors.sort(
        Comparator.comparing((JsonNode c) -> exposure(c).abs())
            .reversed()
            .thenComparing(c -> c.path("instrument").asText()));

    ObjectNode output = JsonNodeFactory.instance.objectNode();
    output.put(
        "summary",
        "%s utilisation on limit %s for desk %s stands at %s%% (%s severity)%s."
            .formatted(
                breach.path("limitType").asText(),
                breach.path("limitId").asText(),
                breach.path("desk").asText(),
                assessment.path("utilisationPct").asText(),
                assessment.path("severity").asText(),
                contributors.isEmpty()
                    ? ""
                    : ", led by " + contributors.get(0).path("instrument").asText()));
    ArrayNode drivers = output.putArray("likelyDrivers");
    contributors.stream()
        .limit(MAX_DRIVERS)
        .forEach(contributor -> {
          ObjectNode driver = drivers.addObject();
          driver.put("instrument", contributor.path("instrument").asText());
          driver.put(
              "rationale",
              "Contributes %s to the limit measure%s."
                  .formatted(
                      exposure(contributor).toPlainString(),
                      contributor.path("dayOverDayChangePct").isNumber()
                          ? ", a day-over-day change of %s%%"
                              .formatted(contributor.path("dayOverDayChangePct").asText())
                          : ""));
        });
    ArrayNode actions = output.putArray("recommendedActions");
    if (escalate) {
      actions.add("Escalate to market risk management in line with the limit framework.");
      actions.add("Review the largest contributing exposures for reduction or hedging.");
    } else {
      actions.add("Monitor utilisation and agree remediation timing with the desk head.");
    }
    return output;
  }

  private ObjectNode triageMarketEvent(JsonNode input) {
    String headline = input.path("headline").asText();
    String text =
        input.path("body").isTextual() ? headline + "\n" + input.path("body").asText() : headline;
    EventCategory category = MarketLexicon.categorise(text);
    Urgency urgency = MarketLexicon.urgency(text, category);
    String lowerText = text.toLowerCase(Locale.ROOT);

    ObjectNode output = JsonNodeFactory.instance.objectNode();
    output.put("category", category.name());
    output.put("urgency", urgency.name());
    ArrayNode assetClasses = output.putArray("affectedAssetClasses");
    MarketLexicon.assetClasses(text).forEach(assetClass -> assetClasses.add(assetClass.name()));
    ArrayNode instruments = output.putArray("affectedInstruments");
    stream(input.path("watchlist"))
        .map(JsonNode::asText)
        .filter(item -> lowerText.contains(item.toLowerCase(Locale.ROOT)))
        .forEach(instruments::add);
    output.put(
        "rationale",
        "Event text indicates a %s event of %s urgency based on its subject and wording."
            .formatted(category.name().toLowerCase(Locale.ROOT).replace('_', ' '), urgency));
    ArrayNode routing = output.putArray("routing");
    MarketLexicon.routing(category, urgency).forEach(target -> routing.add(target.name()));
    output.put("confidence", category == EventCategory.OTHER ? 0.4 : 0.8);
    return output;
  }

  private ModelResponse respond(ModelRequest request, String text) {
    return new ModelResponse(
        text,
        MODEL_ID,
        new TokenUsage(
            estimateTokens(request.systemPrompt().length() + request.userPrompt().length()),
            estimateTokens(text.length())));
  }

  private static BigDecimal exposure(JsonNode contributor) {
    return contributor.path("exposure").decimalValue();
  }

  private static Stream<JsonNode> stream(JsonNode array) {
    return StreamSupport.stream(array.spliterator(), false);
  }

  private static int estimateTokens(int characters) {
    return Math.ceilDiv(characters, CHARS_PER_TOKEN);
  }

  private static void pause(Duration duration) {
    if (duration.isZero() || duration.isNegative()) {
      return;
    }
    try {
      Thread.sleep(duration);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BedrockGatewayException(
          FailureKind.UNAVAILABLE, "Interrupted while waiting for the model", e);
    }
  }
}
