package com.cmg.bedrock.adapter.out.bedrock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmg.bedrock.adapter.out.bedrock.BedrockProperties.FailureType;
import com.cmg.bedrock.application.AiProperties;
import com.cmg.bedrock.application.engine.ModelOutputParser;
import com.cmg.bedrock.application.engine.ParseResult;
import com.cmg.bedrock.application.engine.PromptFactory;
import com.cmg.bedrock.application.engine.WorkflowDefinition;
import com.cmg.bedrock.application.guardrail.Redactor;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.application.workflow.CommentarySummaryWorkflow;
import com.cmg.bedrock.application.workflow.LimitBreachExplanationWorkflow;
import com.cmg.bedrock.application.workflow.MarketEventTriageWorkflow;
import com.cmg.bedrock.domain.Workflow;
import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.Urgency;
import com.cmg.bedrock.support.TestData;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MockBedrockGatewayTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final PromptFactory PROMPTS = new PromptFactory(new AiProperties(true, 512, 0.0));

  private static ValidatorFactory validatorFactory;
  private static ModelOutputParser parser;

  private final CommentarySummaryWorkflow commentary = new CommentarySummaryWorkflow();
  private final LimitBreachExplanationWorkflow limitBreach = new LimitBreachExplanationWorkflow();
  private final MarketEventTriageWorkflow triage = new MarketEventTriageWorkflow();

  @BeforeAll
  static void createParser() {
    validatorFactory = Validation.buildDefaultValidatorFactory();
    parser = new ModelOutputParser(validatorFactory.getValidator(), new Redactor());
  }

  @AfterAll
  static void closeValidatorFactory() {
    validatorFactory.close();
  }

  @Test
  void commentaryOutputSatisfiesTheWorkflowContract() {
    ModelRequest request =
        PROMPTS.build(
            commentary,
            TestData.commentaryCommand(
                "10y UST sold off 6bp. VaR limit utilisation at 92%.",
                "Flow in US0378331005 was two-way.", "EURUSD hedge rolled.", "A fourth entry."));

    ModelResponse response = healthyGateway().converse(request);

    CommentarySummaryWorkflow.ModelOutput output = parse(response, commentary);
    assertThat(output.headline())
        .isEqualTo("RATES-LDN: 4 commentary entries summarised for 2026-12-22");
    assertThat(output.keyPoints()).hasSize(3).first().isEqualTo("10y UST sold off 6bp.");
    assertThat(output.riskFlags()).containsExactly("Limit utilisation or breach referenced");
    assertThat(output.sentiment()).isEqualTo(Sentiment.NEGATIVE);
    assertThat(output.instruments()).containsExactly("US0378331005", "EURUSD");
    assertThat(response.modelId()).isEqualTo(MockBedrockGateway.MODEL_ID);
    assertThat(response.usage().inputTokens()).isPositive();
    assertThat(response.usage().outputTokens()).isEqualTo((response.text().length() + 3) / 4);
  }

  @Test
  void limitBreachOutputSatisfiesTheWorkflowContractAndRanksDrivers() {
    ModelRequest request =
        PROMPTS.build(limitBreach, TestData.limitBreachCommand("5000000", "5900000"));

    LimitBreachExplanationWorkflow.ModelOutput output =
        parse(healthyGateway().converse(request), limitBreach);

    assertThat(output.summary())
        .isEqualTo(
            "VAR utilisation on limit LMT-RATES-VAR-001 for desk RATES-LDN stands at 118.00%"
                + " (MAJOR severity), led by UST 10Y.");
    assertThat(output.likelyDrivers())
        .extracting(LimitBreachExplanationWorkflow.ModelOutput.Driver::instrument)
        .containsExactly("UST 10Y", "UST 30Y", "Bund 10Y");
    assertThat(output.recommendedActions()).first().asString().startsWith("Escalate");
  }

  @Test
  void limitBreachOutputForAWarningDoesNotEscalate() {
    ModelRequest request =
        PROMPTS.build(limitBreach, TestData.limitBreachCommand("5000000", "4600000"));

    LimitBreachExplanationWorkflow.ModelOutput output =
        parse(healthyGateway().converse(request), limitBreach);

    assertThat(output.recommendedActions()).singleElement().asString().startsWith("Monitor");
  }

  @Test
  void triageOutputSatisfiesTheWorkflowContract() {
    ModelRequest request =
        PROMPTS.build(
            triage,
            TestData.marketEventCommand(
                "Rating agency downgrades Acme Corp to Ba1", "ACME 5.25 2031 bonds widened 40bp."));

    MarketEventTriageWorkflow.ModelOutput output =
        parse(healthyGateway().converse(request), triage);

    assertThat(output.category()).isEqualTo(EventCategory.CREDIT);
    assertThat(output.urgency()).isEqualTo(Urgency.HIGH);
    assertThat(output.affectedInstruments()).containsExactly("ACME 5.25 2031");
    assertThat(output.confidence()).isEqualTo(0.8);
  }

  @Test
  void triageOutputForAHeadlineOnlyEventReportsLowerConfidence() {
    ModelRequest request =
        PROMPTS.build(triage, TestData.marketEventCommand("Office closed for the holiday", null));

    MarketEventTriageWorkflow.ModelOutput output =
        parse(healthyGateway().converse(request), triage);

    assertThat(output.category()).isEqualTo(EventCategory.OTHER);
    assertThat(output.confidence()).isEqualTo(0.4);
  }

  @Test
  void isDeterministic() {
    ModelRequest request =
        PROMPTS.build(commentary, TestData.commentaryCommand("Curve steepened 3bp."));
    MockBedrockGateway gateway = healthyGateway();

    assertThat(gateway.converse(request)).isEqualTo(gateway.converse(request));
    assertThat(healthyGateway().converse(request)).isEqualTo(gateway.converse(request));
  }

  @Test
  void simulatesLatency() {
    MockBedrockGateway gateway =
        gateway(Duration.ofMillis(120), 0.0, FailureType.THROTTLING, TIMEOUT);
    ModelRequest request = PROMPTS.build(commentary, TestData.commentaryCommand("Quiet."));

    long startedAt = System.nanoTime();
    gateway.converse(request);

    assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
        .isGreaterThanOrEqualTo(Duration.ofMillis(110));
  }

  @Test
  void timesOutWhenSimulatedLatencyReachesTheCallTimeout() {
    MockBedrockGateway gateway =
        gateway(Duration.ofSeconds(30), 0.0, FailureType.THROTTLING, Duration.ofMillis(80));
    ModelRequest request = PROMPTS.build(commentary, TestData.commentaryCommand("Quiet."));

    long startedAt = System.nanoTime();
    assertThatThrownBy(() -> gateway.converse(request))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.TIMEOUT));
    assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
        .isBetween(Duration.ofMillis(70), Duration.ofSeconds(5));
  }

  @ParameterizedTest
  @CsvSource({"THROTTLING, THROTTLED", "TIMEOUT, TIMEOUT", "UNAVAILABLE, UNAVAILABLE"})
  void injectsTheConfiguredFailure(FailureType type, FailureKind expectedKind) {
    MockBedrockGateway gateway = gateway(Duration.ZERO, 1.0, type, TIMEOUT);
    ModelRequest request = PROMPTS.build(commentary, TestData.commentaryCommand("Quiet."));

    assertThatThrownBy(() -> gateway.converse(request))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class, e -> assertThat(e.kind()).isEqualTo(expectedKind));
  }

  @Test
  void injectsMalformedOutputThatTheOutputGuardrailRejects() {
    MockBedrockGateway gateway = gateway(Duration.ZERO, 1.0, FailureType.MALFORMED_OUTPUT, TIMEOUT);
    ModelRequest request = PROMPTS.build(commentary, TestData.commentaryCommand("Quiet."));

    ModelResponse response = gateway.converse(request);

    assertThat(parser.parse(response.text(), commentary.outputType()))
        .isInstanceOf(ParseResult.Invalid.class);
  }

  @Test
  void spreadsInjectedFailuresEvenlyAndReproducibly() {
    assertThat(failurePattern(gateway(Duration.ZERO, 0.25, FailureType.THROTTLING, TIMEOUT), 8))
        .containsExactly(false, false, false, true, false, false, false, true);
    assertThat(failurePattern(gateway(Duration.ZERO, 0.5, FailureType.THROTTLING, TIMEOUT), 4))
        .containsExactly(false, true, false, true);
    assertThat(failurePattern(healthyGateway(), 4)).containsOnly(false);
  }

  @Test
  void rejectsAPromptWithoutAnInputBlock() {
    ModelRequest noBlock =
        new ModelRequest(Workflow.COMMENTARY_SUMMARY, "system", "no data here", 256, 0.0);
    ModelRequest badJson =
        new ModelRequest(
            Workflow.COMMENTARY_SUMMARY, "system", "<input>not json{</input>", 256, 0.0);

    assertThatThrownBy(() -> healthyGateway().converse(noBlock))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.INVALID_REQUEST));
    assertThatThrownBy(() -> healthyGateway().converse(badJson))
        .isInstanceOfSatisfying(
            BedrockGatewayException.class,
            e -> assertThat(e.kind()).isEqualTo(FailureKind.INVALID_REQUEST));
  }

  private List<Boolean> failurePattern(MockBedrockGateway gateway, int calls) {
    ModelRequest request = PROMPTS.build(commentary, TestData.commentaryCommand("Quiet."));
    List<Boolean> failed = new ArrayList<>();
    for (int i = 0; i < calls; i++) {
      try {
        gateway.converse(request);
        failed.add(false);
      } catch (BedrockGatewayException e) {
        failed.add(true);
      }
    }
    return failed;
  }

  private static <O> O parse(ModelResponse response, WorkflowDefinition<?, O, ?> definition) {
    return switch (parser.parse(response.text(), definition.outputType())) {
      case ParseResult.Valid<O> valid -> valid.value();
      case ParseResult.Invalid<O> invalid ->
          throw new AssertionError("Mock output violates its contract: " + invalid.reason());
    };
  }

  private static MockBedrockGateway healthyGateway() {
    return gateway(Duration.ZERO, 0.0, FailureType.THROTTLING, TIMEOUT);
  }

  private static MockBedrockGateway gateway(
      Duration latency, double failureRate, FailureType failureType, Duration timeout) {
    return new MockBedrockGateway(
        new BedrockProperties.Mock(latency, failureRate, failureType), timeout);
  }
}
