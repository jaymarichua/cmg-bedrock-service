package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.risk.BreachSeverity;
import com.cmg.bedrock.domain.risk.LimitBreachExplanation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

@Schema(
    description =
        "Explanation of a limit utilisation event. Severity, utilisation, excess and escalation"
            + " are computed by fixed rules; only the narrative fields can be model-generated.")
public record LimitBreachExplanationResult(
    @Schema(description = "Severity band derived from utilisation.") BreachSeverity severity,
    @Schema(description = "Whether the observed value exceeds the limit.") boolean breached,
    @Schema(description = "Whether the severity band requires escalation.")
        boolean escalationRequired,
    @Schema(
            description = "Observed value as a percentage of the limit, rounded up to two places.",
            example = "118.00")
        BigDecimal utilisationPct,
    @Schema(description = "Amount above the limit; zero when within the limit.", example = "900000")
        BigDecimal excessAmount,
    @Schema(description = "Narrative explanation.") String summary,
    @Schema(description = "Contributing positions believed to drive utilisation.")
        List<Driver> likelyDrivers,
    @Schema(description = "Risk-control process actions proportionate to the severity.")
        List<String> recommendedActions) {

  @Schema(name = "LimitDriver")
  public record Driver(String instrument, String rationale) {}

  public static LimitBreachExplanationResult from(LimitBreachExplanation explanation) {
    return new LimitBreachExplanationResult(
        explanation.assessment().severity(),
        explanation.assessment().breached(),
        explanation.assessment().escalationRequired(),
        explanation.assessment().utilisationPct(),
        explanation.assessment().excessAmount(),
        explanation.summary(),
        explanation.likelyDrivers().stream()
            .map(driver -> new Driver(driver.instrument(), driver.rationale()))
            .toList(),
        explanation.recommendedActions());
  }
}
