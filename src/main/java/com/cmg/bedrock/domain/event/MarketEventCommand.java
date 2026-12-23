package com.cmg.bedrock.domain.event;

import java.time.Instant;
import java.util.List;

/**
 * Request to triage a market event such as a news headline or exchange notice.
 *
 * @param body optional full text of the event; may be {@code null}
 * @param watchlist instruments the calling desk cares about; triage may only reference these
 */
public record MarketEventCommand(
    String headline, String body, String source, Instant publishedAt, List<String> watchlist) {

  public MarketEventCommand {
    watchlist = List.copyOf(watchlist);
  }

  /** Headline and body joined for text analysis. */
  public String fullText() {
    return body == null ? headline : headline + "\n" + body;
  }
}
