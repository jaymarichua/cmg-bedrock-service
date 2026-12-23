package com.cmg.bedrock.domain.event;

/** Functions a triaged market event can be routed to. */
public enum RoutingTarget {
  TRADING_DESK,
  RISK_MANAGEMENT,
  COMPLIANCE,
  OPERATIONS,
  TREASURY,
  RESEARCH
}
