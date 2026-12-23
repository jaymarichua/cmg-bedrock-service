package com.cmg.bedrock.adapter.in.web;

import com.cmg.bedrock.adapter.in.web.dto.AiResponse;
import com.cmg.bedrock.adapter.in.web.dto.CommentarySummaryRequest;
import com.cmg.bedrock.adapter.in.web.dto.CommentarySummaryResult;
import com.cmg.bedrock.adapter.in.web.dto.LimitBreachExplanationRequest;
import com.cmg.bedrock.adapter.in.web.dto.LimitBreachExplanationResult;
import com.cmg.bedrock.adapter.in.web.dto.MarketEventTriageRequest;
import com.cmg.bedrock.adapter.in.web.dto.MarketEventTriageResult;
import com.cmg.bedrock.application.CapitalMarketsAssistant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST adapter for the AI-assisted capital markets workflows. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(
    name = "AI workflows",
    description =
        "Decision-support workflows. Every response states whether a model or the deterministic"
            + " fallback produced it and which guardrails intervened.")
@ApiResponse(
    responseCode = "400",
    description = "The request body is malformed or fails validation.",
    content =
        @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(
    responseCode = "401",
    description = "No valid API key was presented.",
    content =
        @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(
    responseCode = "403",
    description = "The API key is valid but lacks the ANALYST role.",
    content =
        @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(
    responseCode = "503",
    description = "The model path failed and fallback responses are disabled.",
    content =
        @Content(
            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = ProblemDetail.class)))
public class AiWorkflowController {

  private final CapitalMarketsAssistant assistant;

  public AiWorkflowController(CapitalMarketsAssistant assistant) {
    this.assistant = assistant;
  }

  @PostMapping(path = "/commentary/summaries", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      operationId = "summariseCommentary",
      summary = "Summarise desk commentary",
      description =
          "Condenses a desk's free-text commentary for one business date into a headline, key"
              + " points, risk flags, sentiment and the instruments mentioned.")
  public AiResponse<CommentarySummaryResult> summariseCommentary(
      @Valid @RequestBody CommentarySummaryRequest request) {
    return AiResponse.of(
        assistant.summariseCommentary(request.toCommand()), CommentarySummaryResult::from);
  }

  @PostMapping(
      path = "/risk/limit-breaches/explanations",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      operationId = "explainLimitBreach",
      summary = "Explain a risk limit breach",
      description =
          "Explains the utilisation of a risk limit. Utilisation, excess, severity and the"
              + " escalation decision are computed by fixed rules; the model supplies the"
              + " narrative, likely drivers and recommended process actions.")
  public AiResponse<LimitBreachExplanationResult> explainLimitBreach(
      @Valid @RequestBody LimitBreachExplanationRequest request) {
    return AiResponse.of(
        assistant.explainLimitBreach(request.toCommand()), LimitBreachExplanationResult::from);
  }

  @PostMapping(path = "/market-events/triage", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      operationId = "triageMarketEvent",
      summary = "Triage a market event",
      description =
          "Classifies a market event, rates its urgency, identifies affected asset classes and"
              + " watchlist instruments, and proposes which functions to notify.")
  public AiResponse<MarketEventTriageResult> triageMarketEvent(
      @Valid @RequestBody MarketEventTriageRequest request) {
    return AiResponse.of(
        assistant.triageMarketEvent(request.toCommand()), MarketEventTriageResult::from);
  }
}
