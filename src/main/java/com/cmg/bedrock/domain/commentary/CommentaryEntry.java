package com.cmg.bedrock.domain.commentary;

import java.time.Instant;

/** A single free-text commentary note recorded by a trading desk. */
public record CommentaryEntry(Instant recordedAt, String text) {}
