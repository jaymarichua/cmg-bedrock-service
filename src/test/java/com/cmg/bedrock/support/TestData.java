package com.cmg.bedrock.support;

import com.cmg.bedrock.domain.commentary.CommentaryEntry;
import com.cmg.bedrock.domain.commentary.CommentarySummaryCommand;
import com.cmg.bedrock.domain.event.MarketEventCommand;
import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitType;
import com.cmg.bedrock.domain.risk.PositionContributor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Shared fixtures. API keys match {@code application-test.yml}. */
public final class TestData {

  public static final String ANALYST_KEY = "test-analyst-key-0000000001";
  public static final String OPS_KEY = "test-ops-key-000000000000002";

  public static final String COMMENTARY_PATH = "/api/v1/commentary/summaries";
  public static final String LIMIT_BREACH_PATH = "/api/v1/risk/limit-breaches/explanations";
  public static final String TRIAGE_PATH = "/api/v1/market-events/triage";

  public static final String APPLE_ISIN = "US0378331005";

  public static final String COMMENTARY_JSON =
      """
      {
        "desk": "RATES-LDN",
        "businessDate": "2026-12-22",
        "maxKeyPoints": 2,
        "entries": [
          {
            "recordedAt": "2026-12-22T09:15:00Z",
            "text": "10y UST sold off 6bp after payrolls. VaR utilisation rose to 92% of limit."
          },
          {
            "recordedAt": "2026-12-22T11:40:00Z",
            "text": "Two-way client flow in US0378331005. Liquidity thin in off-the-runs."
          },
          {
            "recordedAt": "2026-12-22T15:05:00Z",
            "text": "EURUSD hedge rolled. Small gain on the curve steepener."
          }
        ]
      }
      """;

  public static final String LIMIT_BREACH_JSON =
      """
      {
        "limitId": "LMT-RATES-VAR-001",
        "limitType": "VAR",
        "desk": "RATES-LDN",
        "currency": "USD",
        "limitValue": 5000000,
        "observedValue": 5900000,
        "observedAt": "2026-12-22T16:30:00Z",
        "contributors": [
          {"instrument": "UST 10Y", "exposure": 2400000, "dayOverDayChangePct": 18.5},
          {"instrument": "UST 30Y", "exposure": 1900000},
          {"instrument": "Bund 10Y", "exposure": -600000, "dayOverDayChangePct": -2}
        ],
        "context": "Desk added duration ahead of the auction; hedge was not rolled."
      }
      """;

  public static final String TRIAGE_JSON =
      """
      {
        "headline": "Rating agency downgrades Acme Corp to Ba1, outlook negative",
        "body": "The agency cited weaker cash flow. ACME 5.25 2031 bonds widened 40bp.",
        "source": "NEWSWIRE",
        "publishedAt": "2026-12-22T14:05:00Z",
        "watchlist": ["ACME 5.25 2031", "EURUSD"]
      }
      """;

  private TestData() {}

  public static CommentarySummaryCommand commentaryCommand(String... texts) {
    Instant recordedAt = Instant.parse("2026-12-22T09:00:00Z");
    return new CommentarySummaryCommand(
        "RATES-LDN",
        LocalDate.parse("2026-12-22"),
        List.of(texts).stream().map(text -> new CommentaryEntry(recordedAt, text)).toList(),
        3);
  }

  public static LimitBreachCommand limitBreachCommand(String limit, String observed) {
    return new LimitBreachCommand(
        "LMT-RATES-VAR-001",
        LimitType.VAR,
        "RATES-LDN",
        "USD",
        new BigDecimal(limit),
        new BigDecimal(observed),
        Instant.parse("2026-12-22T16:30:00Z"),
        List.of(
            new PositionContributor("UST 10Y", new BigDecimal("2400000"), new BigDecimal("18.5")),
            new PositionContributor("UST 30Y", new BigDecimal("1900000"), null),
            new PositionContributor("Bund 10Y", new BigDecimal("-600000"), new BigDecimal("-2")),
            new PositionContributor("Gilt 5Y", new BigDecimal("100000"), null)),
        "Desk added duration ahead of the auction.");
  }

  public static MarketEventCommand marketEventCommand(String headline, String body) {
    return new MarketEventCommand(
        headline,
        body,
        "NEWSWIRE",
        Instant.parse("2026-12-22T14:05:00Z"),
        List.of("ACME 5.25 2031", "EURUSD"));
  }
}
