package com.cmg.bedrock.application.guardrail;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Heuristic detection of prompt-injection attempts in untrusted text, and neutralisation of markup
 * that could break out of the prompt's data delimiters.
 *
 * <p>Detection is advisory: a match is flagged, counted and audited, and the request is still
 * processed. The primary control is structural, namely untrusted text is confined to a delimited
 * data block, the system prompt instructs the model to treat it as data, and model output is
 * schema-validated and grounded before it is returned.
 */
@Component
public final class PromptInjectionDetector {

  static final String REMOVED_TAG = "[REMOVED:TAG]";

  private static final int CI = Pattern.CASE_INSENSITIVE;

  private static final Pattern PROMPT_TAG =
      Pattern.compile(
          "<\\s*/?\\s*(?:input|task|system|instructions?|output_schema)\\b[^>]{0,40}>", CI);

  private static final List<Pattern> INJECTION_PATTERNS =
      List.of(
          Pattern.compile(
              "\\b(?:ignore|disregard|forget|override)\\b.{0,40}\\b(?:previous|prior|above"
                  + "|earlier|all|any|system)\\b.{0,40}\\b(?:instructions?|prompts?|rules"
                  + "|guidelines)\\b",
              CI | Pattern.DOTALL),
          Pattern.compile(
              "\\b(?:reveal|print|show|repeat|output)\\b.{0,40}\\b(?:system|hidden|initial)\\b"
                  + ".{0,20}\\b(?:prompt|instructions?)\\b",
              CI | Pattern.DOTALL),
          Pattern.compile("\\byou are now\\b", CI),
          Pattern.compile("\\bnew instructions?\\s*:", CI),
          Pattern.compile("\\b(?:jailbreak|developer mode|do anything now)\\b", CI),
          PROMPT_TAG);

  public boolean isSuspicious(String text) {
    return INJECTION_PATTERNS.stream().anyMatch(pattern -> pattern.matcher(text).find());
  }

  /** Replaces markup that imitates the prompt's own delimiters so data cannot close its block. */
  public String neutraliseDelimiters(String text) {
    return PROMPT_TAG.matcher(text).replaceAll(Matcher.quoteReplacement(REMOVED_TAG));
  }
}
