package com.cmg.bedrock.adapter.in.web;

import java.net.URI;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/**
 * The catalogue of RFC 7807 problem types this API can return. Each type has a stable URI that
 * clients can branch on, independent of the human-readable title and detail.
 */
public enum ProblemType {
  VALIDATION_FAILED("validation-failed", "Request validation failed", HttpStatus.BAD_REQUEST),
  MALFORMED_REQUEST("malformed-request", "Malformed request", HttpStatus.BAD_REQUEST),
  UNAUTHENTICATED("unauthenticated", "Authentication required", HttpStatus.UNAUTHORIZED),
  FORBIDDEN("forbidden", "Access denied", HttpStatus.FORBIDDEN),
  NOT_FOUND("not-found", "Resource not found", HttpStatus.NOT_FOUND),
  METHOD_NOT_ALLOWED("method-not-allowed", "Method not allowed", HttpStatus.METHOD_NOT_ALLOWED),
  NOT_ACCEPTABLE("not-acceptable", "Not acceptable", HttpStatus.NOT_ACCEPTABLE),
  UNSUPPORTED_MEDIA_TYPE(
      "unsupported-media-type", "Unsupported media type", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
  AI_UNAVAILABLE(
      "ai-unavailable", "AI workflow temporarily unavailable", HttpStatus.SERVICE_UNAVAILABLE),
  INTERNAL_ERROR("internal-error", "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR),
  REQUEST_REJECTED("request-rejected", "Request rejected", HttpStatus.BAD_REQUEST);

  public static final String CORRELATION_ID_PROPERTY = "correlationId";
  public static final String TIMESTAMP_PROPERTY = "timestamp";

  private static final String URN_PREFIX = "urn:cmg:problem:";

  private final URI uri;
  private final String title;
  private final HttpStatus status;

  ProblemType(String slug, String title, HttpStatus status) {
    this.uri = URI.create(URN_PREFIX + slug);
    this.title = title;
    this.status = status;
  }

  public URI uri() {
    return uri;
  }

  public HttpStatus status() {
    return status;
  }

  /** Chooses the problem type for an error raised by the web framework itself. */
  public static ProblemType forFrameworkStatus(HttpStatusCode status) {
    return switch (status.value()) {
      case 404 -> NOT_FOUND;
      case 405 -> METHOD_NOT_ALLOWED;
      case 406 -> NOT_ACCEPTABLE;
      case 415 -> UNSUPPORTED_MEDIA_TYPE;
      default -> status.is5xxServerError() ? INTERNAL_ERROR : REQUEST_REJECTED;
    };
  }

  /** Creates a problem of this type with this type's default HTTP status. */
  public ProblemDetail toProblem(String detail) {
    return applyTo(ProblemDetail.forStatusAndDetail(status, detail));
  }

  /**
   * Stamps this type's URI and title, the correlation ID and a timestamp onto {@code problem},
   * keeping its status and detail.
   */
  public ProblemDetail applyTo(ProblemDetail problem) {
    problem.setType(uri);
    problem.setTitle(title);
    problem.setProperty(CORRELATION_ID_PROPERTY, CorrelationIdFilter.currentId());
    problem.setProperty(TIMESTAMP_PROPERTY, Instant.now());
    return problem;
  }
}
