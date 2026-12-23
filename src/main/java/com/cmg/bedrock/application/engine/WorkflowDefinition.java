package com.cmg.bedrock.application.engine;

import com.cmg.bedrock.domain.Workflow;

/**
 * Everything the {@link AiWorkflowEngine} needs to run one workflow: how to prompt the model, the
 * shape its answer must have, how to ground that answer in the request, and what to return when the
 * model path fails.
 *
 * @param <C> command type; must round-trip through JSON
 * @param <O> the model's structured output, annotated with Bean Validation constraints
 * @param <R> the domain result returned to callers
 */
public interface WorkflowDefinition<C, O, R> {

  Workflow workflow();

  Class<C> commandType();

  Class<O> outputType();

  /** Task instructions for the model. Static text: must not interpolate request content. */
  String task();

  /** Human-readable description of the JSON object the model must return. */
  String outputSchema();

  /** The object serialised into the prompt's data block. Defaults to the sanitised command. */
  default Object promptInput(C sanitisedCommand) {
    return sanitisedCommand;
  }

  /**
   * Converts validated model output into the domain result, removing anything that cannot be traced
   * back to the request and computing any figures deterministically.
   */
  Grounded<R> ground(C sanitisedCommand, O modelOutput);

  /** Produces a deterministic, rule-based result without any model involvement. */
  R fallback(C sanitisedCommand);
}
