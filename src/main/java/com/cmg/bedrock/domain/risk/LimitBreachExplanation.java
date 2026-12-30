package com.cmg.bedrock.domain.risk;

import java.util.List;

/**
 * Explanation of a limit utilisation event: the rule-based {@link LimitAssessment} plus a narrative
 * that is either model-generated or produced by the deterministic fallback.
 */
public record LimitBreachExplanation(
    LimitAssessment assessment,
    String summary,
    List<DriverInsight> likelyDrivers,
    List<String> recommendedActions) {

  public LimitBreachExplanation {
    likelyDrivers = List.copyOf(likelyDrivers);
    recommendedActions = List.copyOf(recommendedActions);
  }
}
