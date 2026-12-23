package com.cmg.bedrock.adapter.in.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * API security settings, bound from {@code cmg.security.*}.
 *
 * @param apiDocsPublic whether the OpenAPI document and Swagger UI are readable without a key
 * @param clients API clients; a client whose key is blank is ignored
 */
@Validated
@ConfigurationProperties("cmg.security")
public record SecurityProperties(
    @DefaultValue("true") boolean apiDocsPublic,
    @NotNull @DefaultValue List<@NotNull @Valid Client> clients) {

  /** Roles an API client can hold. */
  public enum Role {
    /** May call the workflow endpoints under {@code /api/**}. */
    ANALYST,
    /** May read operational endpoints under {@code /actuator/**} beyond basic health. */
    OPS
  }

  /**
   * One API client.
   *
   * @param id stable, non-secret identifier written to logs and audit events
   * @param apiKey the client's secret; injected from the environment, never committed
   */
  public record Client(@NotBlank String id, String apiKey, @NotEmpty Set<@NotNull Role> roles) {

    @Override
    public String toString() {
      return "Client[id=" + id + ", apiKey=<redacted>, roles=" + roles + "]";
    }
  }
}
