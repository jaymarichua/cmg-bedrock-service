package com.cmg.bedrock.domain.commentary;

import java.util.List;

/** Structured end-of-day summary of desk commentary. */
public record CommentarySummary(
    String headline,
    List<String> keyPoints,
    List<String> riskFlags,
    Sentiment sentiment,
    List<String> instruments) {

  public CommentarySummary {
    keyPoints = List.copyOf(keyPoints);
    riskFlags = List.copyOf(riskFlags);
    instruments = List.copyOf(instruments);
  }
}
