package com.cmg.bedrock.application.observability;

import com.cmg.bedrock.application.FallbackReason;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.application.guardrail.RedactionType;
import com.cmg.bedrock.application.port.FailureKind;
import com.cmg.bedrock.application.port.TokenUsage;
import com.cmg.bedrock.domain.Workflow;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Custom Micrometer meters for the AI workflows.
 *
 * <p>All tag values come from enums or configuration, never from request content, so metric
 * cardinality is bounded.
 */
@Component
public final class AiMetrics {

  public static final String WORKFLOW_DURATION = "cmg.ai.workflow.duration";
  public static final String FALLBACKS = "cmg.ai.fallbacks";
  public static final String BEDROCK_CALL_DURATION = "cmg.bedrock.call.duration";
  public static final String BEDROCK_ERRORS = "cmg.bedrock.errors";
  public static final String BEDROCK_RETRIES = "cmg.bedrock.retries";
  public static final String BEDROCK_TOKENS = "cmg.bedrock.tokens";
  public static final String REDACTIONS = "cmg.guardrail.redactions";
  public static final String GUARDRAIL_FLAGS = "cmg.guardrail.flags";

  private static final String WORKFLOW = "workflow";

  /** Fixed histogram buckets sized for model calls; bounded, unlike percentile histograms. */
  private static final Duration[] LATENCY_BUCKETS = {
    Duration.ofMillis(50),
    Duration.ofMillis(100),
    Duration.ofMillis(250),
    Duration.ofMillis(500),
    Duration.ofSeconds(1),
    Duration.ofMillis(2500),
    Duration.ofSeconds(5),
    Duration.ofSeconds(10),
    Duration.ofSeconds(30)
  };

  private final MeterRegistry registry;

  public AiMetrics(MeterRegistry registry) {
    this.registry = registry;
  }

  /**
   * Records the end-to-end duration of one workflow execution.
   *
   * @param source {@code model}, {@code fallback} or {@code unavailable}
   */
  public void workflowCompleted(Workflow workflow, String source, Duration duration) {
    Timer.builder(WORKFLOW_DURATION)
        .description("End-to-end duration of an AI workflow execution")
        .tag(WORKFLOW, workflow.id())
        .tag("source", source)
        .serviceLevelObjectives(LATENCY_BUCKETS)
        .register(registry)
        .record(duration);
  }

  public void fallbackServed(Workflow workflow, FallbackReason reason) {
    Counter.builder(FALLBACKS)
        .description("Responses served by the deterministic fallback instead of the model")
        .tag(WORKFLOW, workflow.id())
        .tag("reason", lower(reason))
        .register(registry)
        .increment();
  }

  /**
   * Records the duration of a single Bedrock call attempt.
   *
   * @param outcome {@code success} or the lower-cased {@link FailureKind}
   */
  public void bedrockCall(Workflow workflow, String mode, String outcome, Duration duration) {
    Timer.builder(BEDROCK_CALL_DURATION)
        .description("Duration of a single Bedrock model call attempt")
        .tag(WORKFLOW, workflow.id())
        .tag("mode", mode)
        .tag("outcome", outcome)
        .serviceLevelObjectives(LATENCY_BUCKETS)
        .register(registry)
        .record(duration);
  }

  public void bedrockError(Workflow workflow, FailureKind kind) {
    Counter.builder(BEDROCK_ERRORS)
        .description("Failed Bedrock model calls by failure kind")
        .tag(WORKFLOW, workflow.id())
        .tag("kind", lower(kind))
        .register(registry)
        .increment();
  }

  public void bedrockRetry(Workflow workflow) {
    Counter.builder(BEDROCK_RETRIES)
        .description("Bedrock model call attempts that were retries")
        .tag(WORKFLOW, workflow.id())
        .register(registry)
        .increment();
  }

  public void tokens(Workflow workflow, String modelId, TokenUsage usage) {
    tokenCounter(workflow, modelId, "input").increment(usage.inputTokens());
    tokenCounter(workflow, modelId, "output").increment(usage.outputTokens());
  }

  public void redactions(Map<RedactionType, Integer> counts) {
    counts.forEach((type, count) ->
        Counter.builder(REDACTIONS)
            .description("Sensitive values masked before a model call")
            .tag("type", lower(type))
            .register(registry)
            .increment(count));
  }

  public void guardrailFlag(Workflow workflow, GuardrailFlag flag) {
    Counter.builder(GUARDRAIL_FLAGS)
        .description("Guardrail interventions on workflow input or model output")
        .tag(WORKFLOW, workflow.id())
        .tag("flag", lower(flag))
        .register(registry)
        .increment();
  }

  private Counter tokenCounter(Workflow workflow, String modelId, String type) {
    return Counter.builder(BEDROCK_TOKENS)
        .description("Tokens consumed by Bedrock model calls")
        .baseUnit("tokens")
        .tag(WORKFLOW, workflow.id())
        .tag("model", modelId)
        .tag("type", type)
        .register(registry);
  }

  private static String lower(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT);
  }
}
