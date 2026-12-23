package com.cmg.bedrock.application.guardrail;

import com.cmg.bedrock.domain.rules.Luhn;
import java.math.BigInteger;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Masks personal data and secrets in free text before it is sent to a model or echoed to a caller.
 *
 * <p>Detection is pattern-based and, where a checksum exists (payment cards, IBANs), checksum
 * verified so that market identifiers such as ISINs, notionals and trade references are left
 * intact. Pattern matching cannot recognise personal names; deployments that need that should add
 * Amazon Bedrock Guardrails sensitive-information filters on top (see {@code
 * BEDROCK_GUARDRAIL_ID}).
 *
 * <p>Rules run in a fixed order, most specific first, and placeholders are never re-matched, which
 * makes redaction idempotent.
 */
@Component
public final class Redactor {

  private static final int CI = Pattern.CASE_INSENSITIVE;

  private static final List<Rule> RULES =
      List.of(
          Rule.of(
              RedactionType.PRIVATE_KEY,
              Pattern.compile(
                  "-----BEGIN [A-Z ]{0,30}PRIVATE KEY-----.*?-----END [A-Z ]{0,30}PRIVATE KEY-----",
                  Pattern.DOTALL)),
          Rule.of(
              RedactionType.JWT,
              Pattern.compile(
                  "\\beyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}")),
          Rule.ofGroup(
              RedactionType.BEARER_TOKEN,
              Pattern.compile("\\bbearer\\s+([A-Za-z0-9._~+/=-]{16,})", CI)),
          Rule.of(RedactionType.AWS_ACCESS_KEY, Pattern.compile("\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b")),
          Rule.ofGroup(
              RedactionType.CREDENTIAL,
              Pattern.compile(
                  "(?:password|passwd|pwd|secret|api[_-]?key|access[_-]?key"
                      + "|(?:auth|access|api|session)[_-]?token)[a-z_-]{0,20}"
                      + "[\"']?\\s*[:=]\\s*[\"']?([^\\s\"',;\\[\\]]{4,})",
                  CI)),
          Rule.of(
              RedactionType.EMAIL,
              Pattern.compile(
                  "\\b[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63})+")),
          new Rule(
              RedactionType.IBAN,
              Pattern.compile(
                  "\\b[A-Z]{2}\\d{2}(?:[A-Z0-9]{11,30}|(?: [A-Z0-9]{4}){2,7}(?: [A-Z0-9]{1,4})?)\\b"),
              0,
              Redactor::ibanLength),
          new Rule(
              RedactionType.PAYMENT_CARD,
              Pattern.compile("(?<![\\w.])\\d(?:[ -]?\\d){12,18}(?![\\w]|\\.\\d)"),
              0,
              candidate -> isPaymentCard(candidate) ? candidate.length() : 0),
          Rule.of(
              RedactionType.US_SSN,
              Pattern.compile("\\b(?!000|666|9\\d\\d)\\d{3}-(?!00)\\d{2}-(?!0000)\\d{4}\\b")),
          Rule.ofGroup(
              RedactionType.ACCOUNT_NUMBER,
              Pattern.compile(
                  "\\b(?:account|acct|a/c)\\.?(?:\\s*(?:no\\.?|number|num|nbr|#))?\\s*[:#-]?\\s*"
                      + "(\\d{6,17})\\b",
                  CI)),
          new Rule(
              RedactionType.PHONE,
              Pattern.compile(
                  "(?<![\\w+])\\+[1-9]\\d{0,2}[ .-]?\\(?\\d{1,4}\\)?(?:[ .-]?\\d{2,4}){2,4}(?!\\d)"),
              0,
              candidate -> isPhoneNumber(candidate) ? candidate.length() : 0));

  /** Returns {@code text} with every detected sensitive value replaced by its placeholder. */
  public RedactionResult redact(String text) {
    Map<RedactionType, Integer> counts = new EnumMap<>(RedactionType.class);
    String current = text;
    for (Rule rule : RULES) {
      current = rule.apply(current, counts);
    }
    return new RedactionResult(current, counts);
  }

  /**
   * Returns how many leading characters of {@code candidate} form a checksum-valid IBAN, or zero.
   * In the printed four-character grouping the pattern can swallow a trailing upper-case word ("...
   * 7034 SELL"), so groups are dropped from the end until the remainder verifies.
   */
  private static int ibanLength(String candidate) {
    String remaining = candidate;
    while (!remaining.isEmpty()) {
      if (isIban(remaining.replace(" ", ""))) {
        return remaining.length();
      }
      int lastSpace = remaining.lastIndexOf(' ');
      remaining = lastSpace < 0 ? "" : remaining.substring(0, lastSpace);
    }
    return 0;
  }

  private static boolean isIban(String compact) {
    if (compact.length() < 15 || compact.length() > 34) {
      return false;
    }
    String rearranged = compact.substring(4) + compact.substring(0, 4);
    StringBuilder numeric = new StringBuilder(rearranged.length() * 2);
    for (char c : rearranged.toCharArray()) {
      numeric.append(Character.getNumericValue(c));
    }
    return new BigInteger(numeric.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
  }

  private static boolean isPaymentCard(String candidate) {
    String digits = candidate.replaceAll("[ -]", "");
    return digits.length() >= 13 && digits.length() <= 19 && Luhn.isValid(digits);
  }

  private static boolean isPhoneNumber(String candidate) {
    long digits = candidate.chars().filter(Character::isDigit).count();
    return digits >= 10 && digits <= 15;
  }

  /**
   * One redaction rule.
   *
   * @param group the capture group holding the sensitive value; zero for the whole match
   * @param acceptedLength how many leading characters of the candidate to redact; zero rejects it
   */
  private record Rule(
      RedactionType type, Pattern pattern, int group, ToIntFunction<String> acceptedLength) {

    static Rule of(RedactionType type, Pattern pattern) {
      return new Rule(type, pattern, 0, String::length);
    }

    static Rule ofGroup(RedactionType type, Pattern pattern) {
      return new Rule(type, pattern, 1, String::length);
    }

    String apply(String text, Map<RedactionType, Integer> counts) {
      Matcher matcher = pattern.matcher(text);
      StringBuilder out = null;
      int copiedUpTo = 0;
      int searchFrom = 0;
      while (searchFrom <= text.length() && matcher.find(searchFrom)) {
        int accepted = acceptedLength.applyAsInt(matcher.group(group));
        if (accepted <= 0) {
          searchFrom = Math.max(matcher.end(), searchFrom + 1);
          continue;
        }
        if (out == null) {
          out = new StringBuilder(text.length());
        }
        int start = matcher.start(group);
        out.append(text, copiedUpTo, start).append(type.placeholder());
        copiedUpTo = start + accepted;
        searchFrom = Math.max(copiedUpTo, searchFrom + 1);
        counts.merge(type, 1, Integer::sum);
      }
      return out == null ? text : out.append(text, copiedUpTo, text.length()).toString();
    }
  }
}
