package com.cmg.bedrock.domain.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Deterministic assessment of an observed value against its limit. All figures returned to callers
 * are computed here with decimal arithmetic so that they are reproducible and never
 * model-generated.
 *
 * @param utilisationPct observed value as a percentage of the limit, rounded up to two places
 * @param excessAmount amount by which the observed value exceeds the limit, zero when within limit
 */
public record LimitAssessment(
    BigDecimal utilisationPct,
    BigDecimal excessAmount,
    BreachSeverity severity,
    boolean breached,
    boolean escalationRequired) {

  private static final BigDecimal HUNDRED = new BigDecimal("100");

  public static LimitAssessment of(BigDecimal limitValue, BigDecimal observedValue) {
    if (limitValue.signum() <= 0) {
      throw new IllegalArgumentException("limitValue must be positive");
    }
    if (observedValue.signum() < 0) {
      throw new IllegalArgumentException("observedValue must not be negative");
    }
    // Severity is banded on the unrounded ratio. Every band boundary is exclusive and the reported
    // figure is rounded up, so the figure never understates utilisation and always falls in the
    // band that was assigned: 100.002% is reported as 100.01% MINOR, never as 100.00%.
    BigDecimal exactUtilisation =
        observedValue.multiply(HUNDRED).divide(limitValue, 10, RoundingMode.UP);
    BreachSeverity severity = BreachSeverity.forUtilisation(exactUtilisation);
    BigDecimal excess = observedValue.subtract(limitValue).max(BigDecimal.ZERO);
    return new LimitAssessment(
        exactUtilisation.setScale(2, RoundingMode.UP),
        excess,
        severity,
        severity.isBreach(),
        severity.requiresEscalation());
  }
}
