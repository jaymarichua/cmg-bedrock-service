package com.cmg.bedrock.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

  private static final String UUID_PATTERN =
      "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

  private final CorrelationIdFilter filter = new CorrelationIdFilter();
  private final MockHttpServletRequest request =
      new MockHttpServletRequest("POST", "/api/v1/market-events/triage");
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @AfterEach
  void clearLoggingContext() {
    MDC.clear();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"abcd1234", "desk-tool.7f3a_2026-12-22", "0123456789abcdef0123456789abcdef"})
  void honoursAWellFormedCallerSuppliedId(String supplied) throws Exception {
    request.addHeader(CorrelationIdFilter.HEADER, supplied);
    AtomicReference<String> seenByHandler = new AtomicReference<>();

    filter.doFilter(request, response, capturingChain(seenByHandler));

    assertThat(seenByHandler).hasValue(supplied);
    assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(supplied);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "short",
        "has space in it",
        "evil\r\nSet-Cookie: session=hijacked",
        "{\"json\":\"injection\"}",
        "<script>alert(1)</script>",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      })
  void replacesAnUnsafeOrMalformedIdWithAGeneratedOne(String supplied) throws Exception {
    request.addHeader(CorrelationIdFilter.HEADER, supplied);
    AtomicReference<String> seenByHandler = new AtomicReference<>();

    filter.doFilter(request, response, capturingChain(seenByHandler));

    assertThat(seenByHandler.get()).matches(UUID_PATTERN);
    assertThat(response.getHeader(CorrelationIdFilter.HEADER))
        .isEqualTo(seenByHandler.get())
        .doesNotContain("\r", "\n");
    assertThat(response.getHeader("Set-Cookie")).isNull();
  }

  @Test
  void generatesAnIdWhenNoneIsSupplied() throws Exception {
    AtomicReference<String> seenByHandler = new AtomicReference<>();

    filter.doFilter(request, response, capturingChain(seenByHandler));

    assertThat(seenByHandler.get()).matches(UUID_PATTERN);
  }

  @Test
  void clearsTheLoggingContextAfterTheRequestEvenWhenTheHandlerFails() {
    FilterChain failing =
        (req, res) -> {
          MDC.put("clientId", "analyst");
          throw new ServletException("handler failed");
        };

    assertThatThrownBy(() -> filter.doFilter(request, response, failing))
        .isInstanceOf(ServletException.class);

    assertThat(CorrelationIdFilter.currentId()).isNull();
    assertThat(MDC.get("clientId")).isNull();
    assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isNotBlank();
  }

  private static FilterChain capturingChain(AtomicReference<String> seen) {
    return new FilterChain() {
      @Override
      public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res)
          throws IOException, ServletException {
        seen.set(CorrelationIdFilter.currentId());
      }
    };
  }
}
