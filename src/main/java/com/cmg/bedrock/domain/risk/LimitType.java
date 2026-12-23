package com.cmg.bedrock.domain.risk;

/** Risk limit families monitored by market risk control. */
public enum LimitType {
  VAR,
  STRESSED_VAR,
  DV01,
  CS01,
  VEGA,
  NOTIONAL,
  CONCENTRATION,
  STOP_LOSS
}
