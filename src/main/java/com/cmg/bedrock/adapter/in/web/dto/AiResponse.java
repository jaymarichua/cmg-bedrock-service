package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.adapter.in.web.CorrelationIdFilter;
import com.cmg.bedrock.application.WorkflowOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.function.Function;

/**
 * Envelope returned by every workflow endpoint: the structured result plus the metadata a consumer
 * needs to judge it.
 */
@Schema(description = "A workflow result with provenance and guardrail metadata.")
public record AiResponse<T>(T result, ResponseMeta meta) {

  public static <D, T> AiResponse<T> of(WorkflowOutcome<D> outcome, Function<D, T> toResult) {
    return new AiResponse<>(
        toResult.apply(outcome.value()),
        ResponseMeta.from(outcome, CorrelationIdFilter.currentId()));
  }
}
