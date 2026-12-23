package com.cmg.bedrock.application.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.cmg.bedrock.domain.commentary.CommentarySummary;
import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.event.AssetClass;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.MarketEventTriage;
import com.cmg.bedrock.domain.event.RoutingTarget;
import com.cmg.bedrock.domain.event.Urgency;
import com.cmg.bedrock.domain.risk.BreachSeverity;
import com.cmg.bedrock.domain.risk.DriverInsight;
import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitBreachExplanation;
import com.cmg.bedrock.domain.risk.LimitType;
import com.cmg.bedrock.support.TestData;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The deterministic fallbacks are product behaviour, not an afterthought, so they are specified.
 */
class WorkflowFallbackTest {

  private final CommentarySummaryWorkflow commentary = new CommentarySummaryWorkflow();
  private final LimitBreachExplanationWorkflow limitBreach = new LimitBreachExplanationWorkflow();
  private final MarketEventTriageWorkflow triage = new MarketEventTriageWorkflow();

  @Test
  void commentaryFallbackIsAnExtractOfTheEntries() {
    CommentarySummary summary =
        commentary.fallback(
            TestData.commentaryCommand(
                "10y UST sold off 6bp. VaR limit utilisation at 92%.",
                "Flow in US0378331005 was two-way.",
                "EURUSD hedge rolled for a small gain.",
                "Fourth entry is beyond the key point cap."));

    assertThat(summary.headline())
        .isEqualTo(
            "RATES-LDN commentary for 2026-12-22: extract of 4 entries (automated summary"
                + " unavailable)");
    assertThat(summary.keyPoints())
        .containsExactly(
            "10y UST sold off 6bp.",
            "Flow in US0378331005 was two-way.",
            "EURUSD hedge rolled for a small gain.");
    assertThat(summary.riskFlags()).containsExactly("Limit utilisation or breach referenced");
    assertThat(summary.sentiment()).isEqualTo(Sentiment.MIXED);
    assertThat(summary.instruments()).containsExactly("US0378331005", "EURUSD");
  }

  @Test
  void commentaryFallbackUsesSingularForOneEntry() {
    assertThat(commentary.fallback(TestData.commentaryCommand("Quiet.")).headline())
        .contains("extract of 1 entry ");
  }

  @Test
  void limitBreachFallbackStatesFiguresAndRanksDriversByAbsoluteExposure() {
    LimitBreachExplanation explanation =
        limitBreach.fallback(TestData.limitBreachCommand("5000000", "5900000"));

    assertThat(explanation.assessment().severity()).isEqualTo(BreachSeverity.MAJOR);
    assertThat(explanation.summary())
        .isEqualTo(
            "VAR limit LMT-RATES-VAR-001 for desk RATES-LDN is at 118.00% utilisation: observed"
                + " USD 5900000 against a limit of USD 5000000, exceeding the limit by USD"
                + " 900000. Severity MAJOR under the standard utilisation bands. Narrative"
                + " analysis is unavailable; figures are rule-based.");
    assertThat(explanation.likelyDrivers())
        .extracting(DriverInsight::instrument)
        .containsExactly("UST 10Y", "UST 30Y", "Bund 10Y");
    assertThat(explanation.likelyDrivers().get(0).rationale())
        .isEqualTo(
            "Among the largest contributions to the limit measure (exposure 2400000,"
                + " day-over-day change 18.5%).");
    assertThat(explanation.likelyDrivers().get(1).rationale())
        .isEqualTo("Among the largest contributions to the limit measure (exposure 1900000).");
  }

  @ParameterizedTest
  @CsvSource({
    "4600000, WARNING,  'Monitor utilisation intraday',             2",
    "5200000, MINOR,    'Notify the desk head',                     2",
    "5900000, MAJOR,    'Escalate to the head of trading',          3",
    "7000000, CRITICAL, 'Escalate immediately to the chief risk',   4"
  })
  void limitBreachFallbackActionsAreProportionateToSeverity(
      String observed, BreachSeverity severity, String firstAction, int actionCount) {
    LimitBreachExplanation explanation =
        limitBreach.fallback(TestData.limitBreachCommand("5000000", observed));

    assertThat(explanation.assessment().severity()).isEqualTo(severity);
    assertThat(explanation.recommendedActions()).hasSize(actionCount);
    assertThat(explanation.recommendedActions().get(0)).startsWith(firstAction);
  }

  @Test
  void limitBreachFallbackHandlesAUtilisationWarningWithoutContributors() {
    LimitBreachCommand command =
        new LimitBreachCommand(
            "LMT-FX-NOTIONAL-7",
            LimitType.NOTIONAL,
            "FX-NYC",
            "EUR",
            new BigDecimal("1000000"),
            new BigDecimal("950000"),
            Instant.parse("2026-12-22T16:30:00Z"),
            List.of(),
            null);

    LimitBreachExplanation explanation = limitBreach.fallback(command);

    assertThat(explanation.summary()).contains("95.00% utilisation", "within the limit");
    assertThat(explanation.likelyDrivers()).isEmpty();
    assertThat(explanation.assessment().breached()).isFalse();
  }

  @Test
  void triageFallbackClassifiesByKeywordWithLowConfidence() {
    MarketEventTriage result =
        triage.fallback(
            TestData.marketEventCommand(
                "Rating agency downgrades Acme Corp to Ba1",
                "ACME 5.25 2031 bonds widened 40bp on the news."));

    assertThat(result.category()).isEqualTo(EventCategory.CREDIT);
    assertThat(result.urgency()).isEqualTo(Urgency.HIGH);
    assertThat(result.affectedAssetClasses()).contains(AssetClass.CREDIT);
    assertThat(result.affectedInstruments()).containsExactly("ACME 5.25 2031");
    assertThat(result.routing())
        .containsExactly(RoutingTarget.TRADING_DESK, RoutingTarget.RISK_MANAGEMENT);
    assertThat(result.confidence()).isEqualTo(MarketEventTriageWorkflow.FALLBACK_CONFIDENCE);
    assertThat(result.rationale()).startsWith("Rule-based keyword triage");
  }

  @Test
  void triageFallbackHandlesHeadlineOnlyEventsWithNoMatches() {
    MarketEventTriage result =
        triage.fallback(TestData.marketEventCommand("Office closed for the holiday", null));

    assertThat(result.category()).isEqualTo(EventCategory.OTHER);
    assertThat(result.urgency()).isEqualTo(Urgency.LOW);
    assertThat(result.affectedAssetClasses()).isEmpty();
    assertThat(result.affectedInstruments()).isEmpty();
    assertThat(result.routing()).containsExactly(RoutingTarget.TRADING_DESK);
  }
}
