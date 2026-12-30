package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.application.FallbackReason;
import com.cmg.bedrock.application.Provenance;
import com.cmg.bedrock.application.WorkflowOutcome;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.application.guardrail.GuardrailReport;
import com.cmg.bedrock.application.guardrail.RedactionType;
import com.cmg.bedrock.application.port.TokenUsage;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Schema(description = "How the result was produced and how far it can be relied upon.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResponseMeta(
    @Schema(description = "Correlation ID of the request, also found in logs and audit events.")
        String correlationId,
    @Schema(description = "Workflow identifier.", example = "commentary-summary") String workflow,
    @Schema(description = "Whether a model or the deterministic fallback produced the result.")
        Source source,
    @Schema(description = "Model that produced the result. Absent for fallback results.")
        String modelId,
    @Schema(description = "Why the fallback was used. Absent for model results.")
        FallbackReason fallbackReason,
    @Schema(description = "Token consumption. Absent for fallback results.") Usage usage,
    @Schema(description = "Time spent calling the model, in milliseconds, including retries.")
        Long modelLatencyMs,
    Guardrails guardrails,
    @Schema(description = "Usage notice that applies to every result.") String notice) {

  static final String NOTICE =
      "AI-assisted output for decision support only. It must be reviewed by an authorised person"
          + " before it informs any trading, risk or client decision.";

  public enum Source {
    MODEL,
    FALLBACK
  }

  @Schema(name = "TokenUsage")
  public record Usage(int inputTokens, int outputTokens, int totalTokens) {}

  @Schema(name = "GuardrailSummary", description = "Guardrail interventions for this request.")
  public record Guardrails(
      @Schema(description = "Number of input values masked before the model call, by type.")
          Map<RedactionType, Integer> redactions,
      @Schema(description = "Interventions applied to the input or the model output.")
          List<GuardrailFlag> flags) {

    static Guardrails from(GuardrailReport report) {
      return new Guardrails(
          new TreeMap<>(report.redactions()), report.flags().stream().sorted().toList());
    }
  }

  public static ResponseMeta from(WorkflowOutcome<?> outcome, String correlationId) {
    String workflow = outcome.workflow().id();
    Guardrails guardrails = Guardrails.from(outcome.guardrails());
    return switch (outcome.provenance()) {
      case Provenance.Model(String modelId, TokenUsage usage, Duration latency) ->
          new ResponseMeta(
              correlationId,
              workflow,
              Source.MODEL,
              modelId,
              null,
              new Usage(usage.inputTokens(), usage.outputTokens(), usage.totalTokens()),
              latency.toMillis(),
              guardrails,
              NOTICE);
      case Provenance.Fallback(FallbackReason reason) ->
          new ResponseMeta(
              correlationId,
              workflow,
              Source.FALLBACK,
              null,
              reason,
              null,
              null,
              guardrails,
              NOTICE);
    };
  }
}
