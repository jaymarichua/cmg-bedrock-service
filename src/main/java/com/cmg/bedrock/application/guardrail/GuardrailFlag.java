package com.cmg.bedrock.application.guardrail;

/** Guardrail interventions reported to the caller and recorded in metrics and audit events. */
public enum GuardrailFlag {
  /** Input text matched a prompt-injection heuristic. The request was still processed. */
  PROMPT_INJECTION_SUSPECTED,
  /** The model referenced instruments that are not present in the request; they were removed. */
  UNGROUNDED_REFERENCES_REMOVED,
  /** The model returned more items than requested; the excess was dropped. */
  OUTPUT_TRUNCATED,
  /** The model output contained sensitive-looking values that were masked before returning. */
  OUTPUT_REDACTED
}
