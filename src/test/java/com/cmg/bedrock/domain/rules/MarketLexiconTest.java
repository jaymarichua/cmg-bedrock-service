package com.cmg.bedrock.domain.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.event.AssetClass;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.RoutingTarget;
import com.cmg.bedrock.domain.event.Urgency;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MarketLexiconTest {

  @ParameterizedTest
  @ValueSource(strings = {"US0378331005", "US912828U816", "GB0002634946", "DE0001102580"})
  void acceptsIsinsWithValidCheckDigit(String isin) {
    assertThat(MarketLexicon.isValidIsin(isin)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"US0378331006", "XS2345678901", "US037833100", "us0378331005", ""})
  void rejectsIsinsWithBadCheckDigitOrShape(String candidate) {
    assertThat(MarketLexicon.isValidIsin(candidate)).isFalse();
  }

  @Test
  void rejectsNullIsin() {
    assertThat(MarketLexicon.isValidIsin(null)).isFalse();
  }

  @Test
  void luhnRejectsEmptyAndNonDigitInput() {
    assertThat(Luhn.isValid("")).isFalse();
    assertThat(Luhn.isValid("4111a11111111111")).isFalse();
    assertThat(Luhn.isValid("4111111111111111")).isTrue();
  }

  @Test
  void extractsValidIsinsAndCurrencyPairsInOrderWithoutDuplicates() {
    List<String> instruments =
        MarketLexicon.instruments(
            List.of(
                "Flow in US0378331005 and EUR/USD; ignore US0378331006.",
                "More US0378331005, then USDJPY."));

    assertThat(instruments).containsExactly("US0378331005", "EUR/USD", "USDJPY");
  }

  @Test
  void firstSentenceStopsAtSentenceEndAndTruncatesLongText() {
    assertThat(MarketLexicon.firstSentence("  Curve steepened 3bp. Flows light.  ", 100))
        .isEqualTo("Curve steepened 3bp.");
    assertThat(MarketLexicon.firstSentence("No terminator here", 100))
        .isEqualTo("No terminator here");
    assertThat(MarketLexicon.firstSentence("abcdefghijklmnopqrstuvwxyz", 10))
        .isEqualTo("abcdefg...");
  }

  @Test
  void firstSentenceDoesNotSplitOnDecimalPoints() {
    assertThat(MarketLexicon.firstSentence("Spreads moved 2.5bp wider today. More later.", 100))
        .isEqualTo("Spreads moved 2.5bp wider today.");
  }

  @ParameterizedTest
  @CsvSource({
    "'Solid gain on the steepener',               POSITIVE",
    "'Book took a loss as spreads widened',       NEGATIVE",
    "'Small gain offset by a loss on the hedge',  MIXED",
    "'Quiet session, nothing to report',          NEUTRAL"
  })
  void classifiesSentiment(String text, Sentiment expected) {
    assertThat(MarketLexicon.sentiment(List.of(text))).isEqualTo(expected);
  }

  @Test
  void raisesEachRiskFlagOnceAcrossEntries() {
    List<String> flags =
        MarketLexicon.riskFlags(
            List.of(
                "VaR limit utilisation at 95%.",
                "Another limit close; margin call received from the counterparty.",
                "System outage delayed bookings."));

    assertThat(flags)
        .containsExactly(
            "Limit utilisation or breach referenced",
            "Operational issue referenced",
            "Counterparty or margin concern referenced");
  }

  @ParameterizedTest
  @CsvSource({
    "'Exchange halts trading after system failure',                 OPERATIONAL,      CRITICAL",
    "'Fed delivers surprise rate cut',                              MONETARY_POLICY,  HIGH",
    "'Regulator opens consultation on reporting rules',             REGULATORY,       MEDIUM",
    "'Agency downgrades Acme Corp to Ba1',                          CREDIT,           HIGH",
    "'Acme announces dividend increase',                            CORPORATE_ACTION, MEDIUM",
    "'New tariff schedule published',                               GEOPOLITICAL,     MEDIUM",
    "'Repo funding stress eases',                                   LIQUIDITY,        MEDIUM",
    "'CPI inflation in line with consensus',                        MACRO,            MEDIUM",
    "'Weather update for the weekend',                              OTHER,            LOW"
  })
  void categorisesEventsAndRatesUrgency(String text, EventCategory category, Urgency urgency) {
    assertThat(MarketLexicon.categorise(text)).isEqualTo(category);
    assertThat(MarketLexicon.urgency(text, category)).isEqualTo(urgency);
  }

  @Test
  void identifiesAffectedAssetClasses() {
    assertThat(MarketLexicon.assetClasses("Treasury yields jump as the dollar rallies; oil slides"))
        .containsExactly(AssetClass.RATES, AssetClass.FX, AssetClass.COMMODITIES);
    assertThat(MarketLexicon.assetClasses("Nothing market related")).isEmpty();
  }

  @Test
  void routesByCategoryAndUrgency() {
    assertThat(MarketLexicon.routing(EventCategory.OTHER, Urgency.LOW))
        .containsExactly(RoutingTarget.TRADING_DESK);
    assertThat(MarketLexicon.routing(EventCategory.REGULATORY, Urgency.MEDIUM))
        .containsExactly(RoutingTarget.TRADING_DESK, RoutingTarget.COMPLIANCE);
    assertThat(MarketLexicon.routing(EventCategory.OPERATIONAL, Urgency.CRITICAL))
        .containsExactly(
            RoutingTarget.TRADING_DESK, RoutingTarget.RISK_MANAGEMENT, RoutingTarget.OPERATIONS);
    assertThat(MarketLexicon.routing(EventCategory.LIQUIDITY, Urgency.MEDIUM))
        .containsExactly(
            RoutingTarget.TRADING_DESK, RoutingTarget.RISK_MANAGEMENT, RoutingTarget.TREASURY);
    assertThat(MarketLexicon.routing(EventCategory.MACRO, Urgency.MEDIUM))
        .containsExactly(RoutingTarget.TRADING_DESK, RoutingTarget.RESEARCH);
  }
}
