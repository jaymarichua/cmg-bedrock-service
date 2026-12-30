package com.cmg.bedrock.domain.risk;

import java.math.BigDecimal;

/**
 * A position contributing to limit utilisation.
 *
 * @param instrument instrument or book identifier as known to the risk system
 * @param exposure contribution to the limit measure, in the limit's unit and currency
 * @param dayOverDayChangePct day-over-day change of the contribution in percent, if known
 */
public record PositionContributor(
    String instrument, BigDecimal exposure, BigDecimal dayOverDayChangePct) {}
