package com.cmg.bedrock.domain.risk;

import java.math.BigDecimal;

/**
 * Severity bands for limit utilisation. Bands are evaluated on utilisation in percent of the limit
 * and are deliberately rule-based: a language model never decides severity.
 */
public enum BreachSeverity {
  /** Up to and including 100% utilisation: within the limit, reported as an early warning. */
  WARNING,
  /** Above 100%, up to and including 110%. */
  MINOR,
  /** Above 110%, up to and including 125%. */
  MAJOR,
  /** Above 125%. */
  CRITICAL;

  private static final BigDecimal BREACH_THRESHOLD = new BigDecimal("100");
  private static final BigDecimal MAJOR_THRESHOLD = new BigDecimal("110");
  private static final BigDecimal CRITICAL_THRESHOLD = new BigDecimal("125");

  public static BreachSeverity forUtilisation(BigDecimal utilisationPct) {
    if (utilisationPct.compareTo(CRITICAL_THRESHOLD) > 0) {
      return CRITICAL;
    }
    if (utilisationPct.compareTo(MAJOR_THRESHOLD) > 0) {
      return MAJOR;
    }
    if (utilisationPct.compareTo(BREACH_THRESHOLD) > 0) {
      return MINOR;
    }
    return WARNING;
  }

  public boolean isBreach() {
    return this != WARNING;
  }

  public boolean requiresEscalation() {
    return this == MAJOR || this == CRITICAL;
  }
}
