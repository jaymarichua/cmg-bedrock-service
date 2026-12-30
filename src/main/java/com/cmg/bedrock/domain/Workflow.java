package com.cmg.bedrock.domain;

/** The AI-assisted capital markets workflows offered by the service. */
public enum Workflow {
  COMMENTARY_SUMMARY("commentary-summary"),
  LIMIT_BREACH_EXPLANATION("limit-breach-explanation"),
  MARKET_EVENT_TRIAGE("market-event-triage");

  private final String id;

  Workflow(String id) {
    this.id = id;
  }

  /** Stable identifier used in API metadata, metric tags and audit records. */
  public String id() {
    return id;
  }
}
