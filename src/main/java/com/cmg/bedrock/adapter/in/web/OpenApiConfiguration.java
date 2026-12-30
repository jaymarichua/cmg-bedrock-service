package com.cmg.bedrock.adapter.in.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Describes the API and its authentication schemes in the generated OpenAPI document. */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

  static final String BEARER_SCHEME = "bearerAuth";
  static final String API_KEY_SCHEME = "apiKeyAuth";
  static final String API_KEY_HEADER = "X-API-Key";

  @Bean
  OpenAPI serviceOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("CMG Bedrock Service")
                .version("v1")
                .description(
                    "Capital markets AI workflows backed by Amazon Bedrock: desk commentary"
                        + " summarisation, risk limit breach explanation and market event"
                        + " triage. Errors are returned as RFC 7807 problem documents.")
                .license(
                    new License()
                        .name("Apache-2.0")
                        .url("https://www.apache.org/licenses/LICENSE-2.0")))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .description("API key presented as `Authorization: Bearer <key>`."))
                .addSecuritySchemes(
                    API_KEY_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name(API_KEY_HEADER)
                        .description("API key presented in the `X-API-Key` header.")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
        .addSecurityItem(new SecurityRequirement().addList(API_KEY_SCHEME));
  }
}
