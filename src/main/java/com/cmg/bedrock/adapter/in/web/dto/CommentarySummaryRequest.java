package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.commentary.CommentaryEntry;
import com.cmg.bedrock.domain.commentary.CommentarySummaryCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Desk commentary to summarise for one business date.")
public record CommentarySummaryRequest(
    @Schema(description = "Desk code.", example = "RATES-LDN")
        @NotNull
        @Pattern(regexp = ApiConstraints.DESK_PATTERN, message = ApiConstraints.DESK_MESSAGE)
        String desk,
    @Schema(description = "Business date the commentary relates to.", example = "2026-12-22")
        @NotNull
        LocalDate businessDate,
    @Schema(description = "Commentary entries, oldest first.") @NotEmpty @Size(max = 50)
        List<@NotNull @Valid Entry> entries,
    @Schema(
            description = "Maximum number of key points to return. Defaults to 5.",
            example = "3",
            defaultValue = "5")
        @Min(1)
        @Max(10)
        Integer maxKeyPoints) {

  static final int DEFAULT_MAX_KEY_POINTS = 5;

  public CommentarySummaryRequest {
    entries = ApiConstraints.immutable(entries);
  }

  @Schema(name = "CommentaryEntry", description = "One free-text commentary note.")
  public record Entry(
      @Schema(description = "When the note was recorded.", example = "2026-12-22T09:15:00Z")
          @NotNull
          Instant recordedAt,
      @Schema(
              description = "Commentary text. Personal data and secrets are masked before use.",
              example = "10y UST sold off 6bp after the strong payrolls print.")
          @NotBlank
          @Size(max = ApiConstraints.MAX_FREE_TEXT)
          String text) {}

  public CommentarySummaryCommand toCommand() {
    return new CommentarySummaryCommand(
        desk,
        businessDate,
        entries.stream()
            .map(entry -> new CommentaryEntry(entry.recordedAt(), entry.text()))
            .toList(),
        maxKeyPoints == null ? DEFAULT_MAX_KEY_POINTS : maxKeyPoints);
  }
}
