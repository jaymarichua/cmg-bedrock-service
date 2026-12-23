package com.cmg.bedrock.domain.rules;

/** Luhn (mod 10) checksum, used by payment card numbers and ISIN check digits. */
public final class Luhn {

  private Luhn() {}

  /** Returns whether {@code digits}, which must contain only ASCII digits, passes the check. */
  public static boolean isValid(CharSequence digits) {
    if (digits.isEmpty()) {
      return false;
    }
    int sum = 0;
    boolean doubleIt = false;
    for (int i = digits.length() - 1; i >= 0; i--) {
      int digit = digits.charAt(i) - '0';
      if (digit < 0 || digit > 9) {
        return false;
      }
      if (doubleIt) {
        digit *= 2;
        if (digit > 9) {
          digit -= 9;
        }
      }
      sum += digit;
      doubleIt = !doubleIt;
    }
    return sum % 10 == 0;
  }
}
