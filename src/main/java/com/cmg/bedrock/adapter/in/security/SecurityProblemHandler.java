package com.cmg.bedrock.adapter.in.security;

import com.cmg.bedrock.adapter.in.web.ProblemType;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Renders authentication and authorisation failures as RFC 7807 problem documents, consistent with
 * errors raised by the controllers. Responses never indicate whether a key was close to valid.
 */
@Component
public final class SecurityProblemHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

  static final String CHALLENGE = "Bearer realm=\"cmg-bedrock-service\"";

  private final ObjectMapper objectMapper;

  public SecurityProblemHandler(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
      throws IOException {
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, CHALLENGE);
    write(
        request,
        response,
        ProblemType.UNAUTHENTICATED.toProblem(
            "A valid API key is required. Present it as 'Authorization: Bearer <key>' or in the"
                + " 'X-API-Key' header."));
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
      throws IOException {
    write(
        request,
        response,
        ProblemType.FORBIDDEN.toProblem(
            "The presented API key is not permitted to access this resource."));
  }

  private void write(
      HttpServletRequest request, HttpServletResponse response, ProblemDetail problem)
      throws IOException {
    problem.setInstance(UriComponentsBuilder.fromPath(request.getRequestURI()).build().toUri());
    response.setStatus(problem.getStatus());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    objectMapper.writeValue(response.getOutputStream(), problem);
  }
}
