package com.cmg.bedrock.adapter.in.security;

import com.cmg.bedrock.adapter.in.security.SecurityProperties.Role;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * HTTP security policy.
 *
 * <ul>
 *   <li>{@code /api/**} requires an API key with the {@code ANALYST} role.
 *   <li>{@code /actuator/health} and its probe groups are open so that orchestrators can check
 *       liveness and readiness; component details are shown only to the {@code OPS} role.
 *   <li>Every other actuator endpoint requires the {@code OPS} role.
 *   <li>The OpenAPI document and Swagger UI are open unless {@code cmg.security.api-docs-public} is
 *       {@code false}, in which case any authenticated client may read them.
 *   <li>Anything else is denied.
 * </ul>
 *
 * <p>The service is stateless and authenticates every request from a header, never from a cookie,
 * so there is no session to ride and CSRF protection is not applicable.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {

  private static final String[] API_DOCS_PATHS = {
    "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"
  };

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ApiClientRegistry registry,
      SecurityProblemHandler problemHandler,
      SecurityProperties properties)
      throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .headers(headers ->
            headers.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
        .exceptionHandling(errors ->
            errors.authenticationEntryPoint(problemHandler).accessDeniedHandler(problemHandler))
        .addFilterBefore(
            new ApiKeyAuthenticationFilter(registry, problemHandler),
            AnonymousAuthenticationFilter.class)
        .authorizeHttpRequests(requests -> {
          requests
              .dispatcherTypeMatchers(DispatcherType.ERROR)
              .permitAll()
              .requestMatchers("/actuator/health", "/actuator/health/**")
              .permitAll()
              .requestMatchers("/actuator/**")
              .hasRole(Role.OPS.name())
              .requestMatchers("/api/**")
              .hasRole(Role.ANALYST.name());
          if (properties.apiDocsPublic()) {
            requests.requestMatchers(API_DOCS_PATHS).permitAll();
          } else {
            requests.requestMatchers(API_DOCS_PATHS).authenticated();
          }
          requests.anyRequest().denyAll();
        });
    return http.build();
  }
}
