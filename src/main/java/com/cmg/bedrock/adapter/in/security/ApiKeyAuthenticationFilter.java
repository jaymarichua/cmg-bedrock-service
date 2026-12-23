package com.cmg.bedrock.adapter.in.security;

import com.cmg.bedrock.adapter.in.security.ApiClientRegistry.ApiClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates a request from an API key presented either as {@code Authorization: Bearer <key>}
 * or in the {@code X-API-Key} header.
 *
 * <p>A request without a credential continues unauthenticated and is accepted or rejected by the
 * authorisation rules. A request with a credential that is not recognised is rejected immediately,
 * even for public endpoints, so a misconfigured client finds out at once.
 */
public final class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

  public static final String API_KEY_HEADER = "X-API-Key";
  public static final String CLIENT_ID_MDC_KEY = "clientId";

  private static final String BEARER_PREFIX = "Bearer ";

  private final ApiClientRegistry registry;
  private final SecurityProblemHandler problemHandler;

  public ApiKeyAuthenticationFilter(
      ApiClientRegistry registry, SecurityProblemHandler problemHandler) {
    this.registry = registry;
    this.problemHandler = problemHandler;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Optional<String> credential = presentedCredential(request);
    if (credential.isEmpty()) {
      chain.doFilter(request, response);
      return;
    }

    Optional<ApiClient> client = registry.authenticate(credential.get());
    if (client.isEmpty()) {
      SecurityContextHolder.clearContext();
      problemHandler.commence(request, response, new BadCredentialsException("Unknown API key"));
      return;
    }

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(toAuthentication(client.get()));
    SecurityContextHolder.setContext(context);
    // Left in place for the access log; CorrelationIdFilter clears the logging context.
    MDC.put(CLIENT_ID_MDC_KEY, client.get().id());
    try {
      chain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private static Optional<String> presentedCredential(HttpServletRequest request) {
    String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (authorization != null
        && authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
      return Optional.of(authorization.substring(BEARER_PREFIX.length()).strip())
          .filter(StringUtils::hasText);
    }
    return Optional.ofNullable(request.getHeader(API_KEY_HEADER)).filter(StringUtils::hasText);
  }

  private static UsernamePasswordAuthenticationToken toAuthentication(ApiClient client) {
    List<SimpleGrantedAuthority> authorities =
        client.roles().stream()
            .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
            .toList();
    return UsernamePasswordAuthenticationToken.authenticated(client.id(), null, authorities);
  }
}
