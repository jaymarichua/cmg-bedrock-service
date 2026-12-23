package com.cmg.bedrock.application.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.cmg.bedrock.application.guardrail.Redactor;
import com.cmg.bedrock.application.workflow.CommentarySummaryWorkflow;
import com.cmg.bedrock.application.workflow.MarketEventTriageWorkflow;
import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.event.EventCategory;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ModelOutputParserTest {

  private static final String VALID_SUMMARY =
      """
      {"headline": "Rates desk steady", "keyPoints": ["Curve steepened 3bp"], "riskFlags": [],
       "sentiment": "NEUTRAL", "instruments": ["EURUSD"]}\
      """;

  private static final String VALID_TRIAGE =
      """
      {"category": "CREDIT", "urgency": "HIGH", "affectedAssetClasses": ["CREDIT"],
       "affectedInstruments": [], "rationale": "Downgrade to high yield", "routing": ["TRADING_DESK"],
       "confidence": 1}\
      """;

  private static ValidatorFactory validatorFactory;
  private static ModelOutputParser parser;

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
  void acceptsAWellFormedObject() {
    ParseResult.Valid<CommentarySummaryWorkflow.ModelOutput> valid =
        expectValid(parser.parse(VALID_SUMMARY, outputType()));

    assertThat(valid.value().headline()).isEqualTo("Rates desk steady");
    assertThat(valid.value().sentiment()).isEqualTo(Sentiment.NEUTRAL);
    assertThat(valid.value().instruments()).containsExactly("EURUSD");
    assertThat(valid.redacted()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "```json\n%s\n```",
        "Here is the summary you asked for:\n%s\nLet me know if you need anything else.",
        "\n\n  %s  \n"
      })
  void toleratesCodeFencesAndSurroundingProse(String wrapper) {
    ParseResult.Valid<CommentarySummaryWorkflow.ModelOutput> valid =
        expectValid(parser.parse(wrapper.formatted(VALID_SUMMARY), outputType()));

    assertThat(valid.value().keyPoints()).containsExactly("Curve steepened 3bp");
  }

  @Test
  void acceptsIntegerForDecimalFieldAndKeepsEnumValues() {
    ParseResult.Valid<MarketEventTriageWorkflow.ModelOutput> valid =
        expectValid(parser.parse(VALID_TRIAGE, MarketEventTriageWorkflow.ModelOutput.class));

    assertThat(valid.value().category()).isEqualTo(EventCategory.CREDIT);
    assertThat(valid.value().confidence()).isEqualTo(1.0);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          empty text                | ''                                                | no JSON object
          refusal without JSON      | I cannot help with that.                          | no JSON object
          truncated object          | {"headline": "Cut off                             | no JSON object
          malformed JSON            | {"headline": "x", }                               | not well-formed JSON
          two objects               | {"a": 1} and {"b": 2}                             | not well-formed JSON
          unknown property          | {"headline":"h","keyPoints":["k"],"riskFlags":[],"sentiment":"NEUTRAL","instruments":[],"advice":"buy"} | does not match schema at advice
          unknown enum value        | {"headline":"h","keyPoints":["k"],"riskFlags":[],"sentiment":"BULLISH","instruments":[]} | does not match schema at sentiment
          number instead of string  | {"headline":42,"keyPoints":["k"],"riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | does not match schema at headline
          string instead of array   | {"headline":"h","keyPoints":"k","riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | does not match schema at keyPoints
          missing required field    | {"headline":"h","riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | violates constraints at keyPoints
          blank headline            | {"headline":"  ","keyPoints":["k"],"riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | violates constraints at headline
          empty key points          | {"headline":"h","keyPoints":[],"riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | violates constraints at keyPoints
          null sentiment            | {"headline":"h","keyPoints":["k"],"riskFlags":[],"sentiment":null,"instruments":[]} | violates constraints at sentiment
          blank list element        | {"headline":"h","keyPoints":["k",""],"riskFlags":[],"sentiment":"NEUTRAL","instruments":[]} | violates constraints at keyPoints[1]
          """)
  void rejectsOutputThatBreaksTheContract(String scenario, String modelText, String reason) {
    assertThat(expectInvalid(parser.parse(modelText, outputType()))).as(scenario).contains(reason);
  }

  @Test
  void rejectsOversizedFields() {
    String longHeadline = "x".repeat(201);
    String text = VALID_SUMMARY.replace("Rates desk steady", longHeadline);

    assertThat(expectInvalid(parser.parse(text, outputType())))
        .contains("violates constraints at headline")
        .doesNotContain(longHeadline);
  }

  @Test
  void rejectsConfidenceOutsideTheUnitInterval() {
    String text = VALID_TRIAGE.replace("\"confidence\": 1", "\"confidence\": 1.5");

    assertThat(expectInvalid(parser.parse(text, MarketEventTriageWorkflow.ModelOutput.class)))
        .contains("confidence");
  }

  @Test
  void masksSensitiveValuesTheModelEmits() {
    String text = VALID_SUMMARY.replace("Curve steepened 3bp", "Ask j.smith@example.com");

    ParseResult.Valid<CommentarySummaryWorkflow.ModelOutput> valid =
        expectValid(parser.parse(text, outputType()));

    assertThat(valid.value().keyPoints()).containsExactly("Ask [REDACTED:EMAIL]");
    assertThat(valid.redacted()).isTrue();
  }

  private static Class<CommentarySummaryWorkflow.ModelOutput> outputType() {
    return CommentarySummaryWorkflow.ModelOutput.class;
  }

  private static <O> ParseResult.Valid<O> expectValid(ParseResult<O> result) {
    return switch (result) {
      case ParseResult.Valid<O> valid -> valid;
      case ParseResult.Invalid<O> invalid ->
          throw new AssertionError("Expected valid output but was rejected: " + invalid.reason());
    };
  }

  private static <O> String expectInvalid(ParseResult<O> result) {
    return switch (result) {
      case ParseResult.Valid<O> valid ->
          throw new AssertionError("Expected rejection but output was accepted");
      case ParseResult.Invalid<O> invalid -> invalid.reason();
    };
  }
}
