package com.cmg.bedrock.application;

import com.cmg.bedrock.application.engine.AiWorkflowEngine;
import com.cmg.bedrock.application.workflow.CommentarySummaryWorkflow;
import com.cmg.bedrock.application.workflow.LimitBreachExplanationWorkflow;
import com.cmg.bedrock.application.workflow.MarketEventTriageWorkflow;
import com.cmg.bedrock.domain.commentary.CommentarySummary;
import com.cmg.bedrock.domain.commentary.CommentarySummaryCommand;
import com.cmg.bedrock.domain.event.MarketEventCommand;
import com.cmg.bedrock.domain.event.MarketEventTriage;
import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitBreachExplanation;
import org.springframework.stereotype.Service;

/** Binds each use case to its workflow definition and runs it through the shared engine. */
@Service
public final class CapitalMarketsAssistantService implements CapitalMarketsAssistant {

  private final AiWorkflowEngine engine;
  private final CommentarySummaryWorkflow commentarySummary;
  private final LimitBreachExplanationWorkflow limitBreachExplanation;
  private final MarketEventTriageWorkflow marketEventTriage;

  public CapitalMarketsAssistantService(
      AiWorkflowEngine engine,
      CommentarySummaryWorkflow commentarySummary,
      LimitBreachExplanationWorkflow limitBreachExplanation,
      MarketEventTriageWorkflow marketEventTriage) {
    this.engine = engine;
    this.commentarySummary = commentarySummary;
    this.limitBreachExplanation = limitBreachExplanation;
    this.marketEventTriage = marketEventTriage;
  }

  @Override
  public WorkflowOutcome<CommentarySummary> summariseCommentary(CommentarySummaryCommand command) {
    return engine.execute(commentarySummary, command);
  }

  @Override
  public WorkflowOutcome<LimitBreachExplanation> explainLimitBreach(LimitBreachCommand command) {
    return engine.execute(limitBreachExplanation, command);
  }

  @Override
  public WorkflowOutcome<MarketEventTriage> triageMarketEvent(MarketEventCommand command) {
    return engine.execute(marketEventTriage, command);
  }
}
