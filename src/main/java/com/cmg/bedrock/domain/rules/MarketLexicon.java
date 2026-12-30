package com.cmg.bedrock.domain.rules;

import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.event.AssetClass;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.RoutingTarget;
import com.cmg.bedrock.domain.event.Urgency;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, keyword-based market heuristics.
 *
 * <p>These rules are intentionally simple and transparent. They back the degraded-mode fallback
 * (when the model is unavailable or its output fails validation) and the mock Bedrock gateway, so
 * that both behave reproducibly without any model call.
 */
public final class MarketLexicon {

  private static final int FLAGS = Pattern.CASE_INSENSITIVE;

  private static final Map<String, Pattern> RISK_FLAGS = new LinkedHashMap<>();
  private static final Map<EventCategory, Pattern> CATEGORIES = new LinkedHashMap<>();
  private static final Map<AssetClass, Pattern> ASSET_CLASSES = new LinkedHashMap<>();

  private static final Pattern POSITIVE =
      word(
          "gain\\w*|profit\\w*|rall(?:y|ied|ies)|tighten\\w*|strong\\w*|outperform\\w*|recover\\w*");
  private static final Pattern NEGATIVE =
      word(
          "loss(?:es)?|sell-?off|sold off|widen\\w*|weak\\w*|breach\\w*|drawdown\\w*|underperform\\w*"
              + "|stress\\w*|illiquid\\w*");

  private static final Pattern CRITICAL_URGENCY =
      word(
          "halt\\w*|suspend\\w*|default\\w*|bankrupt\\w*|outage\\w*|emergency|flash crash"
              + "|circuit breaker");
  private static final Pattern HIGH_URGENCY =
      word(
          "downgrade\\w*|unscheduled|surprise\\w*|unexpected\\w*|sanction\\w*|profit warning"
              + "|margin call\\w*|plunge\\w*|surge\\w*|hike\\w*|cuts?");

  private static final Pattern ISIN = Pattern.compile("\\b[A-Z]{2}[A-Z0-9]{9}\\d\\b");
  private static final String CCY = "(?:EUR|USD|GBP|JPY|CHF|AUD|CAD|NZD|SEK|NOK)";
  private static final Pattern CURRENCY_PAIR = Pattern.compile("\\b" + CCY + "/?" + CCY + "\\b");
  private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s");

  static {
    RISK_FLAGS.put(
        "Limit utilisation or breach referenced", word("limits?|breach\\w*|utili[sz]ation"));
    RISK_FLAGS.put(
        "P&L pressure referenced", word("loss(?:es)?|drawdown\\w*|stop-?loss|underperform\\w*"));
    RISK_FLAGS.put(
        "Liquidity conditions referenced", word("illiquid\\w*|liquidity|bid-ask|bid/ask"));
    RISK_FLAGS.put(
        "Operational issue referenced", word("outage\\w*|fail\\w*|trade breaks?|mis-?book\\w*"));
    RISK_FLAGS.put(
        "Counterparty or margin concern referenced",
        word("margin calls?|counterpart\\w*|collateral"));

    CATEGORIES.put(
        EventCategory.OPERATIONAL,
        word("outage\\w*|halt\\w*|suspend\\w*|system failure|settlement fail\\w*|cyber\\w*"));
    CATEGORIES.put(
        EventCategory.MONETARY_POLICY,
        word(
            "central bank\\w*|federal reserve|fed|fomc|ecb|boe|boj|rate (?:hike|cut|decision)\\w*"
                + "|policy rate\\w*|quantitative (?:easing|tightening)"));
    CATEGORIES.put(
        EventCategory.REGULATORY,
        word(
            "regulat\\w*|sec|fca|esma|cftc|sanction\\w*|enforcement|rule change\\w*|mifid\\w*"
                + "|basel"));
    CATEGORIES.put(
        EventCategory.CREDIT,
        word(
            "downgrade\\w*|upgrade\\w*|default\\w*|rating\\w*|bankrupt\\w*|chapter 11"
                + "|restructur\\w*|credit event\\w*"));
    CATEGORIES.put(
        EventCategory.CORPORATE_ACTION,
        word(
            "merger\\w*|acquisition\\w*|takeover\\w*|dividend\\w*|buyback\\w*|rights issue\\w*"
                + "|spin-?off\\w*|earnings|profit warning\\w*"));
    CATEGORIES.put(
        EventCategory.GEOPOLITICAL,
        word("war|conflict\\w*|election\\w*|tariff\\w*|embargo\\w*|coup|military"));
    CATEGORIES.put(
        EventCategory.LIQUIDITY,
        word("liquidity|funding stress|repo|margin call\\w*|redemption\\w*|illiquid\\w*"));
    CATEGORIES.put(
        EventCategory.MACRO,
        word(
            "inflation|cpi|gdp|payrolls|unemployment|pmi|recession\\w*|retail sales"
                + "|jobs report"));

    ASSET_CLASSES.put(
        AssetClass.RATES,
        word(
            "treasur\\w*|gilts?|bunds?|yields?|swaps?|rates?|bonds?|central bank\\w*"
                + "|federal reserve|fed|ecb|boe|boj"));
    ASSET_CLASSES.put(
        AssetClass.CREDIT,
        word(
            "credit|spreads?|downgrade\\w*|default\\w*|high yield|investment grade|cds"
                + "|rating\\w*"));
    ASSET_CLASSES.put(
        AssetClass.FX,
        word("fx|currenc\\w*|dollar|euro|sterling|yen|devaluation|peg|" + CCY + "/?" + CCY));
    ASSET_CLASSES.put(
        AssetClass.EQUITIES,
        word(
            "equit\\w*|stocks?|shares?|index|indices|earnings|dividend\\w*|ipo|buyback\\w*"
                + "|takeover\\w*"));
    ASSET_CLASSES.put(
        AssetClass.COMMODITIES, word("oil|brent|wti|gold|gas|copper|commodit\\w*|opec\\w*"));
    ASSET_CLASSES.put(
        AssetClass.SECURITISED, word("mbs|abs|clos?|securiti[sz]\\w*|mortgage-backed"));
    ASSET_CLASSES.put(
        AssetClass.MONEY_MARKETS,
        word("repo|commercial paper|money markets?|sofr|sonia|euribor|funding"));
  }

  private MarketLexicon() {}

  /** Returns the first sentence of {@code text}, capped at {@code maxLength} characters. */
  public static String firstSentence(String text, int maxLength) {
    String trimmed = text.strip();
    String sentence = SENTENCE_END.split(trimmed, 2)[0].strip();
    if (sentence.length() <= maxLength) {
      return sentence;
    }
    return sentence.substring(0, maxLength - 3).stripTrailing() + "...";
  }

  public static List<String> riskFlags(Collection<String> texts) {
    List<String> flags = new ArrayList<>();
    RISK_FLAGS.forEach((flag, pattern) -> {
      if (anyMatch(pattern, texts)) {
        flags.add(flag);
      }
    });
    return List.copyOf(flags);
  }

  public static Sentiment sentiment(Collection<String> texts) {
    boolean positive = anyMatch(POSITIVE, texts);
    boolean negative = anyMatch(NEGATIVE, texts);
    if (positive && negative) {
      return Sentiment.MIXED;
    }
    if (positive) {
      return Sentiment.POSITIVE;
    }
    return negative ? Sentiment.NEGATIVE : Sentiment.NEUTRAL;
  }

  /** Extracts checksum-valid ISINs and major currency pairs, in order of first appearance. */
  public static List<String> instruments(Collection<String> texts) {
    Set<String> found = new LinkedHashSet<>();
    for (String text : texts) {
      Matcher isin = ISIN.matcher(text);
      while (isin.find()) {
        if (isValidIsin(isin.group())) {
          found.add(isin.group());
        }
      }
      Matcher pair = CURRENCY_PAIR.matcher(text);
      while (pair.find()) {
        found.add(pair.group());
      }
    }
    return List.copyOf(found);
  }

  public static EventCategory categorise(String text) {
    return CATEGORIES.entrySet().stream()
        .filter(entry -> entry.getValue().matcher(text).find())
        .map(Map.Entry::getKey)
        .findFirst()
        .orElse(EventCategory.OTHER);
  }

  public static Urgency urgency(String text, EventCategory category) {
    if (CRITICAL_URGENCY.matcher(text).find()) {
      return Urgency.CRITICAL;
    }
    if (HIGH_URGENCY.matcher(text).find()) {
      return Urgency.HIGH;
    }
    return category == EventCategory.OTHER ? Urgency.LOW : Urgency.MEDIUM;
  }

  public static List<AssetClass> assetClasses(String text) {
    return ASSET_CLASSES.entrySet().stream()
        .filter(entry -> entry.getValue().matcher(text).find())
        .map(Map.Entry::getKey)
        .toList();
  }

  public static List<RoutingTarget> routing(EventCategory category, Urgency urgency) {
    Set<RoutingTarget> targets = EnumSet.of(RoutingTarget.TRADING_DESK);
    if (urgency.compareTo(Urgency.HIGH) >= 0
        || category == EventCategory.CREDIT
        || category == EventCategory.LIQUIDITY) {
      targets.add(RoutingTarget.RISK_MANAGEMENT);
    }
    switch (category) {
      case REGULATORY -> targets.add(RoutingTarget.COMPLIANCE);
      case OPERATIONAL -> targets.add(RoutingTarget.OPERATIONS);
      case LIQUIDITY, MONETARY_POLICY -> targets.add(RoutingTarget.TREASURY);
      case MACRO -> targets.add(RoutingTarget.RESEARCH);
      case CREDIT, CORPORATE_ACTION, GEOPOLITICAL, OTHER -> {
        // No additional function beyond the desk (and risk, where applicable).
      }
    }
    return List.copyOf(targets);
  }

  /** Validates the ISO 6166 check digit (Luhn over the base-36 expansion of the identifier). */
  public static boolean isValidIsin(String candidate) {
    if (candidate == null || !ISIN.matcher(candidate).matches()) {
      return false;
    }
    StringBuilder digits = new StringBuilder();
    for (char c : candidate.toCharArray()) {
      digits.append(Character.getNumericValue(c));
    }
    return Luhn.isValid(digits);
  }

  private static Pattern word(String alternatives) {
    return Pattern.compile("\\b(?:" + alternatives + ")\\b", FLAGS);
  }

  private static boolean anyMatch(Pattern pattern, Collection<String> texts) {
    return texts.stream().anyMatch(text -> pattern.matcher(text).find());
  }
}
