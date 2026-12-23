package com.cmg.bedrock.domain.event;

/** How quickly a market event needs attention from the receiving function. */
public enum Urgency {
  LOW,
  MEDIUM,
  HIGH,
  CRITICAL
}
