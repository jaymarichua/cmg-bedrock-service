package com.cmg.bedrock.adapter.in.web.dto;

import com.cmg.bedrock.domain.commentary.CommentarySummary;
import com.cmg.bedrock.domain.commentary.Sentiment;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Structured summary of desk commentary.")
public record CommentarySummaryResult(
    @Schema(description = "One-line summary.") String headline,
    @Schema(description = "Key points, most important first.") List<String> keyPoints,
    @Schema(description = "Risk-relevant observations found in the commentary.")
        List<String> riskFlags,
    @Schema(description = "Overall tone of the commentary.") Sentiment sentiment,
    @Schema(description = "Instruments named in the commentary.") List<String> instruments) {

  public static CommentarySummaryResult from(CommentarySummary summary) {
    return new CommentarySummaryResult(
        summary.headline(),
        summary.keyPoints(),
        summary.riskFlags(),
        summary.sentiment(),
        summary.instruments());
  }
}
