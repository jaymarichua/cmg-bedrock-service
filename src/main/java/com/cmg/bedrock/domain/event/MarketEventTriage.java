package com.cmg.bedrock.domain.event;

import java.util.List;

/**
 * Triage decision for a market event.
 *
 * @param confidence self-reported confidence between 0 and 1; advisory only
 */
public record MarketEventTriage(
    EventCategory category,
    Urgency urgency,
    List<AssetClass> affectedAssetClasses,
    List<String> affectedInstruments,
    String rationale,
    List<RoutingTarget> routing,
    double confidence) {

  public MarketEventTriage {
    affectedAssetClasses = List.copyOf(affectedAssetClasses);
    affectedInstruments = List.copyOf(affectedInstruments);
    routing = List.copyOf(routing);
  }
}
