package com.cmg.bedrock.application.observability;

import com.cmg.bedrock.application.Provenance;
import com.cmg.bedrock.application.guardrail.GuardrailReport;
import com.cmg.bedrock.domain.Workflow;
import java.time.Duration;
import java.util.TreeMap;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Component;

/**
 * Emits one structured audit event per AI workflow execution on the {@code cmg.audit} logger.
 *
 * <p>The event records who asked (via the logging context), what was asked (a SHA-256 of the
 * prompt, never the prompt itself), which model answered, what it cost and which guardrails
 * intervened. Route this logger to an immutable store to meet record-keeping obligations.
 */
@Component
public final class AuditLogger {

  public static final String LOGGER_NAME = "cmg.audit";

  private static final Logger AUDIT = LoggerFactory.getLogger(LOGGER_NAME);

  /**
   * Records a workflow execution.
   *
   * @param outcome {@code model}, {@code fallback}, or {@code unavailable} when the model path
   *     failed and no fallback was served
   */
  public void record(
      Workflow workflow,
      String outcome,
      Provenance provenance,
      GuardrailReport guardrails,
      String promptVersion,
      String promptSha256,
      Duration duration) {
    LoggingEventBuilder event =
        AUDIT
            .atInfo()
            .addKeyValue("event", "ai_workflow_execution")
            .addKeyValue("workflow", workflow.id())
            .addKeyValue("outcome", outcome)
            .addKeyValue("promptVersion", promptVersion)
            .addKeyValue("promptSha256", promptSha256)
            .addKeyValue("durationMs", duration.toMillis())
            .addKeyValue("redactions", new TreeMap<>(guardrails.redactions()).toString())
            .addKeyValue("guardrailFlags", new TreeSet<>(guardrails.flags()).toString());

    LoggingEventBuilder complete =
        switch (provenance) {
          case Provenance.Model model ->
              event
                  .addKeyValue("modelId", model.modelId())
                  .addKeyValue("inputTokens", model.usage().inputTokens())
                  .addKeyValue("outputTokens", model.usage().outputTokens())
                  .addKeyValue("modelLatencyMs", model.latency().toMillis());
          case Provenance.Fallback fallback ->
              event.addKeyValue("fallbackReason", fallback.reason().name());
        };
    complete.log("AI workflow execution recorded");
  }
}
