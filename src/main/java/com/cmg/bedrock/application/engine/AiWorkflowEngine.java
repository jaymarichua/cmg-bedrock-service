package com.cmg.bedrock.application.engine;

import com.cmg.bedrock.application.AiProperties;
import com.cmg.bedrock.application.AiUnavailableException;
import com.cmg.bedrock.application.FallbackReason;
import com.cmg.bedrock.application.Provenance;
import com.cmg.bedrock.application.WorkflowOutcome;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.application.guardrail.GuardrailReport;
import com.cmg.bedrock.application.guardrail.InputSanitiser;
import com.cmg.bedrock.application.guardrail.SanitisedInput;
import com.cmg.bedrock.application.observability.AiMetrics;
import com.cmg.bedrock.application.observability.AuditLogger;
import com.cmg.bedrock.application.port.BedrockGateway;
import com.cmg.bedrock.application.port.BedrockGatewayException;
import com.cmg.bedrock.application.port.ModelRequest;
import com.cmg.bedrock.application.port.ModelResponse;
import com.cmg.bedrock.domain.Workflow;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Runs a workflow through the same controlled pipeline every time:
 *
 * <ol>
 *   <li>sanitise the command (redaction, delimiter neutralisation, injection heuristics);
 *   <li>build the prompt and call the model through the {@link BedrockGateway} port;
 *   <li>parse and validate the model output, then ground it in the request;
 *   <li>on any failure of steps 2 or 3, degrade to the workflow's deterministic fallback, or fail
 *       with {@link AiUnavailableException} if fallback is disabled;
 *   <li>record metrics and an audit event.
 * </ol>
 */
@Service
public final class AiWorkflowEngine {

  public static final String SOURCE_MODEL = "model";
  public static final String SOURCE_FALLBACK = "fallback";
  public static final String SOURCE_UNAVAILABLE = "unavailable";

  private static final Logger log = LoggerFactory.getLogger(AiWorkflowEngine.class);

  private final BedrockGateway gateway;
  private final InputSanitiser sanitiser;
  private final PromptFactory prompts;
  private final ModelOutputParser parser;
  private final AiProperties properties;
  private final AiMetrics metrics;
  private final AuditLogger audit;

  public AiWorkflowEngine(
      BedrockGateway gateway,
      InputSanitiser sanitiser,
      PromptFactory prompts,
      ModelOutputParser parser,
      AiProperties properties,
      AiMetrics metrics,
      AuditLogger audit) {
    this.gateway = gateway;
    this.sanitiser = sanitiser;
    this.prompts = prompts;
    this.parser = parser;
    this.properties = properties;
    this.metrics = metrics;
    this.audit = audit;
  }

  public <C, O, R> WorkflowOutcome<R> execute(WorkflowDefinition<C, O, R> definition, C command) {
    long startedAt = System.nanoTime();
    Workflow workflow = definition.workflow();

    SanitisedInput<C> input = sanitiser.sanitise(command, definition.commandType());
    Set<GuardrailFlag> flags = EnumSet.noneOf(GuardrailFlag.class);
    if (input.injectionSuspected()) {
      flags.add(GuardrailFlag.PROMPT_INJECTION_SUSPECTED);
    }
    ModelRequest request = prompts.build(definition, input.value());

    Attempt<R> attempt = attempt(definition, input.value(), request);

    R value;
    Provenance provenance;
    String source;
    FallbackReason unservedFailure = null;
    switch (attempt) {
      case Attempt.Generated<R> generated -> {
        value = generated.value();
        provenance = generated.provenance();
        flags.addAll(generated.flags());
        source = SOURCE_MODEL;
      }
      case Attempt.Failed<R> failed -> {
        provenance = new Provenance.Fallback(failed.reason());
        if (properties.fallbackEnabled()) {
          value = definition.fallback(input.value());
          source = SOURCE_FALLBACK;
          metrics.fallbackServed(workflow, failed.reason());
        } else {
          value = null;
          source = SOURCE_UNAVAILABLE;
          unservedFailure = failed.reason();
        }
      }
    }

    GuardrailReport guardrails = new GuardrailReport(input.redactions(), flags);
    Duration duration = Duration.ofNanos(System.nanoTime() - startedAt);
    metrics.redactions(guardrails.redactions());
    guardrails.flags().forEach(flag -> metrics.guardrailFlag(workflow, flag));
    metrics.workflowCompleted(workflow, source, duration);
    audit.record(
        workflow,
        source,
        provenance,
        guardrails,
        PromptFactory.PROMPT_VERSION,
        sha256(request.userPrompt()),
        duration);

    if (unservedFailure != null) {
      throw new AiUnavailableException(workflow, unservedFailure);
    }
    return new WorkflowOutcome<>(workflow, value, provenance, guardrails);
  }

  private <C, O, R> Attempt<R> attempt(
      WorkflowDefinition<C, O, R> definition, C sanitisedCommand, ModelRequest request) {
    long startedAt = System.nanoTime();
    ModelResponse response;
    try {
      response = gateway.converse(request);
    } catch (BedrockGatewayException e) {
      log.atWarn()
          .addKeyValue("workflow", definition.workflow().id())
          .addKeyValue("failureKind", e.kind().name())
          .log("Model call failed: {}", e.getMessage());
      return new Attempt.Failed<>(FallbackReason.from(e.kind()));
    }
    Duration latency = Duration.ofNanos(System.nanoTime() - startedAt);

    return switch (parser.parse(response.text(), definition.outputType())) {
      case ParseResult.Valid<O> valid -> {
        Grounded<R> grounded = definition.ground(sanitisedCommand, valid.value());
        Set<GuardrailFlag> flags = EnumSet.noneOf(GuardrailFlag.class);
        flags.addAll(grounded.flags());
        if (valid.redacted()) {
          flags.add(GuardrailFlag.OUTPUT_REDACTED);
        }
        yield new Attempt.Generated<>(
            grounded.value(),
            new Provenance.Model(response.modelId(), response.usage(), latency),
            flags);
      }
      case ParseResult.Invalid<O> invalid -> {
        log.atWarn()
            .addKeyValue("workflow", definition.workflow().id())
            .addKeyValue("modelId", response.modelId())
            .log("Model output rejected: {}", invalid.reason());
        yield new Attempt.Failed<>(FallbackReason.INVALID_MODEL_OUTPUT);
      }
    };
  }

  private static String sha256(String text) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required by the Java platform", e);
    }
  }

  /** Outcome of the model path, before fallback policy is applied. */
  private sealed interface Attempt<R> {

    record Generated<R>(R value, Provenance.Model provenance, Set<GuardrailFlag> flags)
        implements Attempt<R> {}

    record Failed<R>(FallbackReason reason) implements Attempt<R> {}
  }
}
