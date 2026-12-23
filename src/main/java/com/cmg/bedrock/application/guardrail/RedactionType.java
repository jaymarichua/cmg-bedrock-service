package com.cmg.bedrock.application.guardrail;

/** Categories of personal data and secrets that are masked before any text reaches a model. */
public enum RedactionType {
  PRIVATE_KEY,
  JWT,
  BEARER_TOKEN,
  AWS_ACCESS_KEY,
  CREDENTIAL,
  EMAIL,
  IBAN,
  PAYMENT_CARD,
  US_SSN,
  ACCOUNT_NUMBER,
  PHONE;

  /** The token that replaces a redacted value, for example {@code [REDACTED:EMAIL]}. */
  public String placeholder() {
    return "[REDACTED:" + name() + "]";
  }
}
