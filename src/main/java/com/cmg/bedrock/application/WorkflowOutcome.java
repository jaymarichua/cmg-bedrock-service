package com.cmg.bedrock.application;

import com.cmg.bedrock.application.guardrail.GuardrailReport;
import com.cmg.bedrock.domain.Workflow;

/**
 * The result of running a workflow, together with the information a consumer needs to decide how
 * far to trust it.
 */
public record WorkflowOutcome<R>(
    Workflow workflow, R value, Provenance provenance, GuardrailReport guardrails) {}
