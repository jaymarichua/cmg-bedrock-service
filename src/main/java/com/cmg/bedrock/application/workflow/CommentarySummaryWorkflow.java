package com.cmg.bedrock.application.workflow;

import com.cmg.bedrock.application.engine.Grounded;
import com.cmg.bedrock.application.engine.WorkflowDefinition;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.domain.Workflow;
import com.cmg.bedrock.domain.commentary.CommentarySummary;
import com.cmg.bedrock.domain.commentary.CommentarySummaryCommand;
import com.cmg.bedrock.domain.commentary.Sentiment;
import com.cmg.bedrock.domain.rules.MarketLexicon;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Summarises a desk's free-text commentary for one business date. */
@Component
public final class CommentarySummaryWorkflow
    implements WorkflowDefinition<
        CommentarySummaryCommand, CommentarySummaryWorkflow.ModelOutput, CommentarySummary> {

  private static final int MAX_KEY_POINT_LENGTH = 400;

  /** The JSON object the model must return. */
  public record ModelOutput(
      @NotBlank @Size(max = 200) String headline,
      @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = MAX_KEY_POINT_LENGTH) String> keyPoints,
      @NotNull @Size(max = 10) List<@NotBlank @Size(max = 200) String> riskFlags,
      @NotNull Sentiment sentiment,
      @NotNull @Size(max = 50) List<@NotBlank @Size(max = 64) String> instruments) {}

  @Override
  public Workflow workflow() {
    return Workflow.COMMENTARY_SUMMARY;
  }

  @Override
  public Class<CommentarySummaryCommand> commandType() {
    return CommentarySummaryCommand.class;
  }

  @Override
  public Class<ModelOutput> outputType() {
    return ModelOutput.class;
  }

  @Override
  public String task() {
    return """
    Summarise the trading desk commentary entries in the input into an end-of-day note for \
    the head of desk. Produce at most `maxKeyPoints` key points, ordered by importance. List \
    risk flags such as limit usage, liquidity conditions, P&L drawdowns, and operational or \
    counterparty issues. Classify the overall sentiment of the commentary. List only \
    instruments that are named verbatim in the entries.
    """;
  }

  @Override
  public String outputSchema() {
    return """
    {
      "headline": string, at most 200 characters,
      "keyPoints": array of 1 to `maxKeyPoints` strings, each at most 400 characters,
      "riskFlags": array of 0 to 10 strings, each at most 200 characters,
      "sentiment": one of "POSITIVE", "NEUTRAL", "NEGATIVE", "MIXED",
      "instruments": array of strings copied verbatim from the entries
    }
    """;
  }

  @Override
  public Grounded<CommentarySummary> ground(CommentarySummaryCommand command, ModelOutput output) {
    Set<GuardrailFlag> flags = EnumSet.noneOf(GuardrailFlag.class);

    List<String> keyPoints = output.keyPoints();
    if (keyPoints.size() > command.maxKeyPoints()) {
      keyPoints = keyPoints.subList(0, command.maxKeyPoints());
      flags.add(GuardrailFlag.OUTPUT_TRUNCATED);
    }

    String corpus = String.join("\n", command.texts()).toLowerCase(Locale.ROOT);
    List<String> instruments =
        output.instruments().stream()
            .filter(instrument -> corpus.contains(instrument.toLowerCase(Locale.ROOT)))
            .distinct()
            .toList();
    if (output.instruments().stream().distinct().count() != instruments.size()) {
      flags.add(GuardrailFlag.UNGROUNDED_REFERENCES_REMOVED);
    }

    return new Grounded<>(
        new CommentarySummary(
            output.headline(), keyPoints, output.riskFlags(), output.sentiment(), instruments),
        flags);
  }

  @Override
  public CommentarySummary fallback(CommentarySummaryCommand command) {
    List<String> texts = command.texts();
    return new CommentarySummary(
        "%s commentary for %s: extract of %d %s (automated summary unavailable)"
            .formatted(
                command.desk(),
                command.businessDate(),
                texts.size(),
                texts.size() == 1 ? "entry" : "entries"),
        texts.stream()
            .limit(command.maxKeyPoints())
            .map(text -> MarketLexicon.firstSentence(text, MAX_KEY_POINT_LENGTH))
            .toList(),
        MarketLexicon.riskFlags(texts),
        MarketLexicon.sentiment(texts),
        MarketLexicon.instruments(texts));
  }
}
