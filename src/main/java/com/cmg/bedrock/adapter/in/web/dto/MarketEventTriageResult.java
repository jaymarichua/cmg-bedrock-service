package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.event.AssetClass;
import com.cmg.bedrock.domain.event.EventCategory;
import com.cmg.bedrock.domain.event.MarketEventTriage;
import com.cmg.bedrock.domain.event.RoutingTarget;
import com.cmg.bedrock.domain.event.Urgency;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Triage decision for a market event.")
public record MarketEventTriageResult(
    EventCategory category,
    Urgency urgency,
    @Schema(description = "Asset classes the event is expected to affect.")
        List<AssetClass> affectedAssetClasses,
    @Schema(description = "Affected instruments; always a subset of the request's watchlist.")
        List<String> affectedInstruments,
    @Schema(description = "Why the event was classified this way.") String rationale,
    @Schema(description = "Functions that should be notified.") List<RoutingTarget> routing,
    @Schema(description = "Advisory confidence between 0 and 1.", example = "0.8")
        double confidence) {

  public static MarketEventTriageResult from(MarketEventTriage triage) {
    return new MarketEventTriageResult(
        triage.category(),
        triage.urgency(),
        triage.affectedAssetClasses(),
        triage.affectedInstruments(),
        triage.rationale(),
        triage.routing(),
        triage.confidence());
  }
}
