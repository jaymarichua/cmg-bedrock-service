package com.cmg.bedrock.adapter.in.web.dto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Shared request constraints. Limits bound prompt size, and therefore model cost and latency. */
final class ApiConstraints {

  static final String DESK_PATTERN = "[A-Z][A-Z0-9-]{1,23}";
  static final String DESK_MESSAGE = "must be an upper-case desk code such as RATES-LDN";

  static final String CURRENCY_PATTERN = "[A-Z]{3}";
  static final String CURRENCY_MESSAGE = "must be an ISO 4217 currency code such as USD";

  static final String IDENTIFIER_PATTERN = "[A-Za-z0-9][A-Za-z0-9._:/ -]{0,63}";
  static final String IDENTIFIER_MESSAGE =
      "must be 1 to 64 characters: letters, digits, space and . _ : / -";

  static final int MAX_FREE_TEXT = 2000;
  static final int MAX_EVENT_BODY = 5000;

  private ApiConstraints() {}

  /**
   * Returns an unmodifiable copy of a list received from the wire. Unlike {@link List#copyOf}, this
   * tolerates a {@code null} list and {@code null} elements, which Bean Validation reports as field
   * errors after binding rather than failing deserialisation.
   */
  static <T> List<T> immutable(List<T> list) {
    return list == null ? null : Collections.unmodifiableList(new ArrayList<>(list));
  }
}
