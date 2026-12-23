package com.cmg.bedrock.domain.commentary;

import java.time.LocalDate;
import java.util.List;

/** Request to condense a desk's commentary for one business date into a structured summary. */
public record CommentarySummaryCommand(
    String desk, LocalDate businessDate, List<CommentaryEntry> entries, int maxKeyPoints) {

  public CommentarySummaryCommand {
    entries = List.copyOf(entries);
  }

  public List<String> texts() {
    return entries.stream().map(CommentaryEntry::text).toList();
  }
}
