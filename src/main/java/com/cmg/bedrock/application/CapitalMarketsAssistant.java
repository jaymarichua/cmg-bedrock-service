package com.cmg.bedrock.application;

import com.cmg.bedrock.domain.commentary.CommentarySummary;
import com.cmg.bedrock.domain.commentary.CommentarySummaryCommand;
import com.cmg.bedrock.domain.event.MarketEventCommand;
import com.cmg.bedrock.domain.event.MarketEventTriage;
import com.cmg.bedrock.domain.risk.LimitBreachCommand;
import com.cmg.bedrock.domain.risk.LimitBreachExplanation;

/** Inbound port: the AI-assisted use cases offered to driving adapters such as the REST API. */
public interface CapitalMarketsAssistant {

  WorkflowOutcome<CommentarySummary> summariseCommentary(CommentarySummaryCommand command);

  WorkflowOutcome<LimitBreachExplanation> explainLimitBreach(LimitBreachCommand command);

  WorkflowOutcome<MarketEventTriage> triageMarketEvent(MarketEventCommand command);
}
