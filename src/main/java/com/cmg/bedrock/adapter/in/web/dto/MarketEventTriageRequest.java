package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.event.MarketEventCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

@Schema(description = "A market event to classify and route.")
public record MarketEventTriageRequest(
    @Schema(
            description = "Event headline.",
            example = "Moody's downgrades Acme Corp to Ba1, outlook negative")
        @NotBlank
        @Size(max = 300)
        String headline,
    @Schema(description = "Optional full text of the event.")
        @Size(max = ApiConstraints.MAX_EVENT_BODY)
        String body,
    @Schema(description = "Publisher of the event.", example = "NEWSWIRE")
        @NotNull
        @Pattern(
            regexp = ApiConstraints.IDENTIFIER_PATTERN,
            message = ApiConstraints.IDENTIFIER_MESSAGE)
        String source,
    @Schema(description = "When the event was published.", example = "2026-12-22T14:05:00Z")
        @NotNull
        Instant publishedAt,
    @Schema(
            description =
                "Instruments the desk watches. Triage only ever reports instruments from this"
                    + " list.",
            example = "[\"ACME 5.25 2031\", \"EURUSD\"]")
        @NotNull
        @Size(max = 50)
        List<
                @NotNull
                @Pattern(
                    regexp = ApiConstraints.IDENTIFIER_PATTERN,
                    message = ApiConstraints.IDENTIFIER_MESSAGE)
                String>
            watchlist) {

  public MarketEventTriageRequest {
    watchlist = ApiConstraints.immutable(watchlist);
  }

  public MarketEventCommand toCommand() {
    return new MarketEventCommand(
        headline, body == null || body.isBlank() ? null : body, source, publishedAt, watchlist);
  }
}
