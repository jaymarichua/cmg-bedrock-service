package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitType;
import com.cmg.bedrock.domain.risk.PositionContributor;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(description = "A risk limit and its observed utilisation, to be explained.")
public record LimitBreachExplanationRequest(
    @Schema(description = "Identifier of the limit.", example = "LMT-RATES-VAR-001")
        @NotNull
        @Pattern(
            regexp = ApiConstraints.IDENTIFIER_PATTERN,
            message = ApiConstraints.IDENTIFIER_MESSAGE)
        String limitId,
    @Schema(description = "Limit family.") @NotNull LimitType limitType,
    @Schema(description = "Desk code.", example = "RATES-LDN")
        @NotNull
        @Pattern(regexp = ApiConstraints.DESK_PATTERN, message = ApiConstraints.DESK_MESSAGE)
        String desk,
    @Schema(description = "Currency of the limit and observed values.", example = "USD")
        @NotNull
        @Pattern(
            regexp = ApiConstraints.CURRENCY_PATTERN,
            message = ApiConstraints.CURRENCY_MESSAGE)
        String currency,
    @Schema(description = "Approved limit, as a positive magnitude.", example = "5000000")
        @NotNull
        @DecimalMin(value = "0", inclusive = false)
        @Digits(integer = 18, fraction = 4)
        BigDecimal limitValue,
    @Schema(description = "Observed value, as a non-negative magnitude.", example = "5900000")
        @NotNull
        @DecimalMin("0")
        @Digits(integer = 18, fraction = 4)
        BigDecimal observedValue,
    @Schema(description = "When the value was observed.", example = "2026-12-22T16:30:00Z") @NotNull
        Instant observedAt,
    @Schema(description = "Positions contributing to utilisation. May be empty.")
        @NotNull
        @Size(max = 25)
        List<@NotNull @Valid Contributor> contributors,
    @Schema(
            description = "Optional analyst context. Personal data and secrets are masked.",
            example = "Desk added duration ahead of the auction; hedge was not rolled.")
        @Size(max = ApiConstraints.MAX_FREE_TEXT)
        String context) {

  public LimitBreachExplanationRequest {
    contributors = ApiConstraints.immutable(contributors);
  }

  @Schema(name = "LimitContributor", description = "A position contributing to the limit measure.")
  public record Contributor(
      @Schema(description = "Instrument or book identifier.", example = "UST 10Y")
          @NotNull
          @Pattern(
              regexp = ApiConstraints.IDENTIFIER_PATTERN,
              message = ApiConstraints.IDENTIFIER_MESSAGE)
          String instrument,
      @Schema(description = "Contribution in the limit's unit and currency.", example = "2400000")
          @NotNull
          @Digits(integer = 18, fraction = 4)
          BigDecimal exposure,
      @Schema(description = "Day-over-day change in percent, if known.", example = "18.5")
          @Digits(integer = 6, fraction = 4)
          BigDecimal dayOverDayChangePct) {}

  public LimitBreachCommand toCommand() {
    return new LimitBreachCommand(
        limitId,
        limitType,
        desk,
        currency,
        limitValue,
        observedValue,
        observedAt,
        contributors.stream()
            .map(
                c -> new PositionContributor(c.instrument(), c.exposure(), c.dayOverDayChangePct()))
            .toList(),
        context == null || context.isBlank() ? null : context);
  }
}
