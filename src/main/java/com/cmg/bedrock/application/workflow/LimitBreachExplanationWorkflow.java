package com.cmg.bedrock.application.workflow;

import com.cmg.bedrock.application.engine.Grounded;
import com.cmg.bedrock.application.engine.WorkflowDefinition;
import com.cmg.bedrock.application.guardrail.GuardrailFlag;
import com.cmg.bedrock.domain.Workflow;
import com.cmg.bedrock.domain.risk.BreachSeverity;
import com.cmg.bedrock.domain.risk.DriverInsight;
import com.cmg.bedrock.domain.risk.LimitAssessment;
import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitBreachExplanation;
import com.cmg.bedrock.domain.risk.PositionContributor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Explains the utilisation of a risk limit.
 *
 * <p>The model contributes narrative only. Utilisation, excess, severity and the escalation
 * decision are computed by {@link LimitAssessment} and are given to the model as facts.
 */
@Component
public final class LimitBreachExplanationWorkflow
    implements WorkflowDefinition<
        LimitBreachCommand, LimitBreachExplanationWorkflow.ModelOutput, LimitBreachExplanation> {

  private static final int MAX_FALLBACK_DRIVERS = 3;

  /** The data block placed in the prompt: the request plus the rule-based assessment. */
  public record PromptInput(LimitBreachCommand breach, LimitAssessment assessment) {}

  /** The JSON object the model must return. */
  public record ModelOutput(
      @NotBlank @Size(max = 800) String summary,
      @NotNull @Size(max = 5) List<@NotNull @Valid Driver> likelyDrivers,
      @NotEmpty @Size(max = 6) List<@NotBlank @Size(max = 300) String> recommendedActions) {

    public record Driver(
        @NotBlank @Size(max = 64) String instrument, @NotBlank @Size(max = 300) String rationale) {}
  }

  @Override
  public Workflow workflow() {
    return Workflow.LIMIT_BREACH_EXPLANATION;
  }

  @Override
  public Class<LimitBreachCommand> commandType() {
    return LimitBreachCommand.class;
  }

  @Override
  public Class<ModelOutput> outputType() {
    return ModelOutput.class;
  }

  @Override
  public String task() {
    return """
    Explain the risk limit utilisation described in `breach` for a market risk officer. The \
    `assessment` object holds the authoritative utilisation, excess, severity and escalation \
    decision: restate them only as given and never recompute or contradict them. Identify the \
    most likely drivers using only instruments listed in `breach.contributors`. Recommend \
    risk-control process actions proportionate to the severity, such as monitoring, \
    notification, escalation or exposure reduction; do not recommend specific trades.
    """;
  }

  @Override
  public String outputSchema() {
    return """
    {
      "summary": string, at most 800 characters,
      "likelyDrivers": array of 0 to 5 objects {
        "instrument": string copied verbatim from `breach.contributors[].instrument`,
        "rationale": string, at most 300 characters
      },
      "recommendedActions": array of 1 to 6 strings, each at most 300 characters
    }
    """;
  }

  @Override
  public Object promptInput(LimitBreachCommand command) {
    return new PromptInput(command, assess(command));
  }

  @Override
  public Grounded<LimitBreachExplanation> ground(LimitBreachCommand command, ModelOutput output) {
    Set<GuardrailFlag> flags = EnumSet.noneOf(GuardrailFlag.class);
    List<DriverInsight> drivers = new ArrayList<>();
    for (ModelOutput.Driver driver : output.likelyDrivers()) {
      Optional<String> known = knownInstrument(command, driver.instrument());
      if (known.isPresent()) {
        drivers.add(new DriverInsight(known.get(), driver.rationale()));
      } else {
        flags.add(GuardrailFlag.UNGROUNDED_REFERENCES_REMOVED);
      }
    }
    return new Grounded<>(
        new LimitBreachExplanation(
            assess(command), output.summary(), drivers, output.recommendedActions()),
        flags);
  }

  @Override
  public LimitBreachExplanation fallback(LimitBreachCommand command) {
    LimitAssessment assessment = assess(command);
    return new LimitBreachExplanation(
        assessment,
        fallbackSummary(command, assessment),
        command.contributors().stream()
            .sorted(Comparator.comparing((PositionContributor c) -> c.exposure().abs()).reversed())
            .limit(MAX_FALLBACK_DRIVERS)
            .map(LimitBreachExplanationWorkflow::fallbackDriver)
            .toList(),
        playbook(assessment.severity()));
  }

  private static LimitAssessment assess(LimitBreachCommand command) {
    return LimitAssessment.of(command.limitValue(), command.observedValue());
  }

  private static Optional<String> knownInstrument(LimitBreachCommand command, String candidate) {
    return command.contributors().stream()
        .map(PositionContributor::instrument)
        .filter(instrument -> instrument.equalsIgnoreCase(candidate.strip()))
        .findFirst();
  }

  private static String fallbackSummary(LimitBreachCommand command, LimitAssessment assessment) {
    String position =
        assessment.breached()
            ? "exceeding the limit by %s %s"
                .formatted(command.currency(), assessment.excessAmount().toPlainString())
            : "within the limit";
    return ("%s limit %s for desk %s is at %s%% utilisation: observed %s %s against a limit of"
            + " %s %s, %s. Severity %s under the standard utilisation bands. Narrative analysis"
            + " is unavailable; figures are rule-based.")
        .formatted(
            command.limitType(),
            command.limitId(),
            command.desk(),
            assessment.utilisationPct().toPlainString(),
            command.currency(),
            command.observedValue().toPlainString(),
            command.currency(),
            command.limitValue().toPlainString(),
            position,
            assessment.severity());
  }

  private static DriverInsight fallbackDriver(PositionContributor contributor) {
    String change =
        contributor.dayOverDayChangePct() == null
            ? ""
            : ", day-over-day change %s%%"
                .formatted(contributor.dayOverDayChangePct().toPlainString());
    return new DriverInsight(
        contributor.instrument(),
        "Among the largest contributions to the limit measure (exposure %s%s)."
            .formatted(contributor.exposure().toPlainString(), change));
  }

  private static List<String> playbook(BreachSeverity severity) {
    return switch (severity) {
      case WARNING ->
          List.of(
              "Monitor utilisation intraday and review positions approaching the limit.",
              "Confirm with market risk control that the limit calibration is current.");
      case MINOR ->
          List.of(
              "Notify the desk head and market risk control of the breach.",
              "Agree a remediation plan or a temporary limit increase before end of day.");
      case MAJOR ->
          List.of(
              "Escalate to the head of trading and the market risk officer.",
              "Reduce or hedge the largest contributing exposures.",
              "Record the breach and the remediation plan in the limit management system.");
      case CRITICAL ->
          List.of(
              "Escalate immediately to the chief risk officer and the head of trading.",
              "Stop risk-increasing activity on the affected book until utilisation is within"
                  + " limit.",
              "Reduce or hedge the largest contributing exposures.",
              "Record the breach and the remediation plan in the limit management system.");
    };
  }
}
