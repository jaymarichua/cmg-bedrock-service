package com.cmg.bedrock.adapter.in.web;

import com.cmg.bedrock.application.AiUnavailableException;
import com.fasterxml.jackson.core.exc.StreamReadException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Renders every error as an RFC 7807 {@code application/problem+json} document with a stable
 * problem type, the correlation ID and a timestamp.
 *
 * <p>Details are written for API consumers: they name the offending field but never echo request
 * content, stack traces or internal class names.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  static final String ERRORS_PROPERTY = "errors";
  static final String REASON_PROPERTY = "reason";
  static final String RETRY_AFTER_SECONDS = "30";

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
  private static final int MAX_ECHOED_NAME_LENGTH = 64;

  /** One invalid field in a request body. */
  public record FieldViolation(String field, String message) {}

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> violations =
        Stream.concat(
                ex.getBindingResult().getFieldErrors().stream()
                    .map(e -> new FieldViolation(e.getField(), e.getDefaultMessage())),
                ex.getBindingResult().getGlobalErrors().stream()
                    .map(e -> new FieldViolation(e.getObjectName(), e.getDefaultMessage())))
            .sorted(
                Comparator.comparing(FieldViolation::field).thenComparing(FieldViolation::message))
            .toList();
    ProblemDetail problem =
        ProblemType.VALIDATION_FAILED.toProblem(
            "The request body has %d invalid %s."
                .formatted(violations.size(), violations.size() == 1 ? "field" : "fields"));
    problem.setProperty(ERRORS_PROPERTY, violations);
    return super.handleExceptionInternal(ex, problem, headers, status, request);
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem = ProblemType.MALFORMED_REQUEST.toProblem(describe(ex.getCause()));
    return super.handleExceptionInternal(ex, problem, headers, status, request);
  }

  /** Catches every other exception raised by Spring MVC and gives it a typed problem body. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ProblemDetail problem;
    if (body instanceof ProblemDetail supplied) {
      problem = supplied;
    } else if (ex instanceof ErrorResponse errorResponse) {
      problem = errorResponse.getBody();
    } else {
      problem = ProblemDetail.forStatus(status);
    }
    ProblemType type = ProblemType.forFrameworkStatus(status);
    if (type == ProblemType.INTERNAL_ERROR) {
      log.error("Request failed inside the web framework", ex);
      problem.setDetail("The request could not be processed.");
    }
    return super.handleExceptionInternal(ex, type.applyTo(problem), headers, status, request);
  }

  @ExceptionHandler(AiUnavailableException.class)
  ResponseEntity<ProblemDetail> handleAiUnavailable(AiUnavailableException ex) {
    ProblemDetail problem =
        ProblemType.AI_UNAVAILABLE.toProblem(
            "The %s workflow cannot be served right now and fallback responses are disabled."
                .formatted(ex.workflow().id()));
    problem.setProperty(REASON_PROPERTY, ex.reason());
    return ResponseEntity.status(problem.getStatus())
        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
        .body(problem);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
    log.error("Unhandled exception while processing request", ex);
    ProblemDetail problem =
        ProblemType.INTERNAL_ERROR.toProblem(
            "An unexpected error occurred. Quote the correlation ID when reporting it.");
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  private static String describe(Throwable cause) {
    return switch (cause) {
      case UnrecognizedPropertyException e ->
          "Unknown property '%s'.".formatted(abbreviate(e.getPropertyName()));
      case InvalidFormatException e -> "Invalid value for '%s'.".formatted(path(e));
      case MismatchedInputException e when e.getPath().isEmpty() ->
          "The request body must be a single JSON object.";
      case MismatchedInputException e -> "Missing value or wrong type for '%s'.".formatted(path(e));
      case StreamReadException e -> "The request body is not well-formed JSON.";
      case null, default -> "The request body is missing or unreadable.";
    };
  }

  private static String path(JsonMappingException e) {
    String path =
        e.getPath().stream()
            .map(reference ->
                reference.getFieldName() != null
                    ? abbreviate(reference.getFieldName())
                    : "[" + reference.getIndex() + "]")
            .collect(Collectors.joining("."))
            .replace(".[", "[");
    return path.isEmpty() ? "body" : path;
  }

  private static String abbreviate(String name) {
    return name.length() <= MAX_ECHOED_NAME_LENGTH
        ? name
        : name.substring(0, MAX_ECHOED_NAME_LENGTH) + "...";
  }
}
