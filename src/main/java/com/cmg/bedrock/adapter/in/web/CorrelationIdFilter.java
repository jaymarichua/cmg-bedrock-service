package com.cmg.bedrock.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Establishes the correlation ID for a request and emits one access log event when it completes.
 *
 * <p>A caller-supplied {@code X-Correlation-Id} is honoured only if it is a short, log-safe token;
 * anything else is replaced by a generated UUID. The ID is placed in the logging context, so every
 * log and audit event written while handling the request carries it, and it is echoed in the
 * response header and in every Problem Details body. The filter runs ahead of Spring Security so
 * that rejected requests are correlated too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Correlation-Id";
  public static final String MDC_KEY = "correlationId";

  private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);
  private static final Pattern ACCEPTABLE_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");
  private static final String ACTUATOR_PREFIX = "/actuator";

  /** Returns the correlation ID of the request being handled on this thread, if any. */
  public static String currentId() {
    return MDC.get(MDC_KEY);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String supplied = request.getHeader(HEADER);
    String correlationId =
        supplied != null && ACCEPTABLE_ID.matcher(supplied).matches()
            ? supplied
            : UUID.randomUUID().toString();

    MDC.put(MDC_KEY, correlationId);
    response.setHeader(HEADER, correlationId);
    long startedAt = System.nanoTime();
    try {
      chain.doFilter(request, response);
    } finally {
      // Probe and scrape traffic is logged at debug level to keep the access log meaningful.
      Level level = request.getRequestURI().startsWith(ACTUATOR_PREFIX) ? Level.DEBUG : Level.INFO;
      log.atLevel(level)
          .addKeyValue("httpMethod", request.getMethod())
          .addKeyValue("httpPath", request.getRequestURI())
          .addKeyValue("httpStatus", response.getStatus())
          .addKeyValue("durationMs", (System.nanoTime() - startedAt) / 1_000_000)
          .log("HTTP request completed");
      // This is the outermost application filter, so nothing may outlive the request on a
      // pooled thread, including the client ID added by the authentication filter.
      MDC.clear();
    }
  }
}
