package com.cmg.bedrock.application.workflow;

import com.cmg.bedrock.application.engine.Grounded;
import com.cmg.bedrock.application.engine.WorkflowDefinition;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.domain.Workflow;
import com.cmg.bedrock.domain.event.AssetClass;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.MarketEventCommand;
import com.cmg.bedrock.domain.event.MarketEventTriage;
import com.cmg.bedrock.domain.event.RoutingTarget;
import com.cmg.bedrock.domain.event.Urgency;
import com.cmg.bedrock.domain.rules.MarketLexicon;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Classifies a market event and decides who needs to see it and how urgently. */
@Component
public final class MarketEventTriageWorkflow
    implements WorkflowDefinition<
        MarketEventCommand, MarketEventTriageWorkflow.ModelOutput, MarketEventTriage> {

  /** Confidence reported for rule-based triage; deliberately low to prompt human review. */
  static final double FALLBACK_CONFIDENCE = 0.3;

  /** The JSON object the model must return. */
  public record ModelOutput(
      @NotNull EventCategory category,
      @NotNull Urgency urgency,
      @NotNull @Size(max = 7) List<@NotNull AssetClass> affectedAssetClasses,
      @NotNull @Size(max = 50) List<@NotBlank @Size(max = 64) String> affectedInstruments,
      @NotBlank @Size(max = 600) String rationale,
      @NotEmpty @Size(max = 6) List<@NotNull RoutingTarget> routing,
      @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double confidence) {}

  @Override
  public Workflow workflow() {
    return Workflow.MARKET_EVENT_TRIAGE;
  }

  @Override
  public Class<MarketEventCommand> commandType() {
    return MarketEventCommand.class;
  }

  @Override
  public Class<ModelOutput> outputType() {
    return ModelOutput.class;
  }

  @Override
  public String task() {
    return """
    Triage the market event in the input for a trading floor. Classify its category and \
    urgency, list the asset classes it affects, and select which instruments from \
    `watchlist` are affected. Choose the functions that must be notified. Give a short \
    rationale grounded in the event text, and a confidence between 0 and 1.
    """;
  }

  @Override
  public String outputSchema() {
    return """
    {
      "category": one of "MONETARY_POLICY", "MACRO", "CREDIT", "CORPORATE_ACTION", \
    "REGULATORY", "GEOPOLITICAL", "LIQUIDITY", "OPERATIONAL", "OTHER",
      "urgency": one of "LOW", "MEDIUM", "HIGH", "CRITICAL",
      "affectedAssetClasses": array of "RATES", "CREDIT", "FX", "EQUITIES", "COMMODITIES", \
    "SECURITISED", "MONEY_MARKETS",
      "affectedInstruments": array of strings copied verbatim from `watchlist`,
      "rationale": string, at most 600 characters,
      "routing": non-empty array of "TRADING_DESK", "RISK_MANAGEMENT", "COMPLIANCE", \
    "OPERATIONS", "TREASURY", "RESEARCH",
      "confidence": number between 0 and 1
    }
    """;
  }

  @Override
  public Grounded<MarketEventTriage> ground(MarketEventCommand command, ModelOutput output) {
    Set<GuardrailFlag> flags = EnumSet.noneOf(GuardrailFlag.class);
    List<String> instruments = new ArrayList<>();
    for (String candidate : output.affectedInstruments()) {
      Optional<String> watched =
          command.watchlist().stream()
              .filter(item -> item.equalsIgnoreCase(candidate.strip()))
              .findFirst();
      if (watched.isEmpty()) {
        flags.add(GuardrailFlag.UNGROUNDED_REFERENCES_REMOVED);
      } else if (!instruments.contains(watched.get())) {
        instruments.add(watched.get());
      }
    }
    return new Grounded<>(
        new MarketEventTriage(
            output.category(),
            output.urgency(),
            output.affectedAssetClasses().stream().distinct().toList(),
            instruments,
            output.rationale(),
            output.routing().stream().distinct().toList(),
            output.confidence()),
        flags);
  }

  @Override
  public MarketEventTriage fallback(MarketEventCommand command) {
    String text = command.fullText();
    EventCategory category = MarketLexicon.categorise(text);
    Urgency urgency = MarketLexicon.urgency(text, category);
    return new MarketEventTriage(
        category,
        urgency,
        MarketLexicon.assetClasses(text),
        mentionedWatchlistItems(command),
        "Rule-based keyword triage; model assessment unavailable. Treat as indicative and"
            + " confirm manually.",
        MarketLexicon.routing(category, urgency),
        FALLBACK_CONFIDENCE);
  }

  /** Watchlist items that appear verbatim, ignoring case, in the event text. */
  public static List<String> mentionedWatchlistItems(MarketEventCommand command) {
    String text = command.fullText().toLowerCase(Locale.ROOT);
    return command.watchlist().stream()
        .filter(item -> text.contains(item.toLowerCase(Locale.ROOT)))
        .toList();
  }
}
