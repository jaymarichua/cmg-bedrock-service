package com.cmg.bedrock.domain.risk;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Request to explain the utilisation of a risk limit.
 *
 * @param context optional free-text context from the risk analyst; may be {@code null}
 */
public record LimitBreachCommand(
    String limitId,
    LimitType limitType,
    String desk,
    String currency,
    BigDecimal limitValue,
    BigDecimal observedValue,
    Instant observedAt,
    List<PositionContributor> contributors,
    String context) {

  public LimitBreachCommand {
    contributors = List.copyOf(contributors);
  }
}
