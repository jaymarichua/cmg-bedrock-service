package com.cmg.bedrock.adapter.in.security;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static com.cmg.bedrock.support.ApiRequests.bearer;
import static com.cmg.bedrock.support.ApiRequests.opsGet;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cmg.bedrock.adapter.in.web.CorrelationIdFilter;
import com.cmg.bedrock.support.ApiIntegrationTest;
import com.cmg.bedrock.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@ApiIntegrationTest
class ApiSecurityTest {

  private static final String[] WORKFLOW_PATHS = {
    TestData.COMMENTARY_PATH, TestData.LIMIT_BREACH_PATH, TestData.TRIAGE_PATH
  };

  @Autowired private MockMvc mockMvc;

  @Test
  void rejectsWorkflowCallsWithoutACredential() throws Exception {
    for (String path : WORKFLOW_PATHS) {
      expectUnauthenticated(mockMvc.perform(jsonPost(path)))
          .andExpect(jsonPath("$.instance").value(path));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Bearer wrong-key-0000000000000",
        "Bearer test-analyst-key-000000000",
        "Bearer TEST-ANALYST-KEY-0000000001",
        "Basic dGVzdC1hbmFseXN0OnRlc3Q=",
        "Bearer ",
        "test-analyst-key-0000000001"
      })
  void rejectsInvalidOrUnsupportedAuthorizationHeaders(String authorization) throws Exception {
    expectUnauthenticated(
        mockMvc.perform(
            jsonPost(TestData.TRIAGE_PATH).header(HttpHeaders.AUTHORIZATION, authorization)));
  }

  @Test
  void rejectsAnUnknownApiKeyHeader() throws Exception {
    expectUnauthenticated(
        mockMvc.perform(
            jsonPost(TestData.TRIAGE_PATH)
                .header(ApiKeyAuthenticationFilter.API_KEY_HEADER, "wrong-key-0000000000000")));
  }

  @Test
  void neverEchoesThePresentedCredential() throws Exception {
    mockMvc
        .perform(
            jsonPost(TestData.TRIAGE_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer leaked-secret-value-123456"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().string(not(containsString("leaked-secret-value"))));
  }

  @Test
  void acceptsTheAnalystKeyAsBearerTokenInAnyCase() throws Exception {
    mockMvc
        .perform(
            jsonPost(TestData.TRIAGE_PATH)
                .header(HttpHeaders.AUTHORIZATION, "bearer " + TestData.ANALYST_KEY))
        .andExpect(status().isOk());
  }

  @Test
  void acceptsTheAnalystKeyInTheApiKeyHeader() throws Exception {
    mockMvc
        .perform(
            jsonPost(TestData.TRIAGE_PATH)
                .header(ApiKeyAuthenticationFilter.API_KEY_HEADER, TestData.ANALYST_KEY))
        .andExpect(status().isOk());
  }

  @Test
  void forbidsTheOpsKeyFromCallingWorkflows() throws Exception {
    for (String path : WORKFLOW_PATHS) {
      expectForbidden(
          mockMvc.perform(
              jsonPost(path).header(HttpHeaders.AUTHORIZATION, bearer(TestData.OPS_KEY))));
    }
  }

  @Test
  void healthAndProbesAreOpenButRevealNoDetailToAnonymousCallers() throws Exception {
    mockMvc
        .perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components").doesNotExist());
    mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
  }

  @Test
  void healthDetailIsShownToOpsOnly() throws Exception {
    mockMvc
        .perform(opsGet("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.components.bedrock.details.mode").value("MOCK"))
        .andExpect(jsonPath("$.components.bedrock.details.circuitBreaker").value("CLOSED"));
    mockMvc
        .perform(
            get("/actuator/health").header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.components").doesNotExist());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/actuator",
        "/actuator/info",
        "/actuator/metrics",
        "/actuator/metrics/jvm.memory.used",
        "/actuator/prometheus",
        "/actuator/sbom",
        "/actuator/env",
        "/actuator/heapdump",
        "/actuator/loggers"
      })
  void sensitiveActuatorEndpointsRequireTheOpsRole(String path) throws Exception {
    expectUnauthenticated(mockMvc.perform(get(path)));
    expectForbidden(
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY))));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/actuator/info", "/actuator/metrics", "/actuator/metrics/jvm.memory.used"})
  void opsCanReadExposedActuatorEndpoints(String path) throws Exception {
    mockMvc.perform(opsGet(path)).andExpect(status().isOk());
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/env", "/actuator/heapdump", "/actuator/loggers"})
  void unexposedActuatorEndpointsDoNotExistEvenForOps(String path) throws Exception {
    mockMvc.perform(opsGet(path)).andExpect(status().isNotFound());
  }

  @Test
  void deniesEverythingOutsideTheDeclaredSurface() throws Exception {
    expectUnauthenticated(mockMvc.perform(get("/")));
    expectUnauthenticated(mockMvc.perform(get("/internal/admin")));
    expectForbidden(
        mockMvc.perform(
            get("/internal/admin")
                .header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY))));
    expectForbidden(mockMvc.perform(opsGet("/error")));
  }

  @Test
  void apiDocumentationIsPublicByDefault() throws Exception {
    mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
  }

  @Test
  void anUnknownCredentialIsRejectedEvenOnPublicEndpoints() throws Exception {
    expectUnauthenticated(
        mockMvc.perform(
            get("/actuator/health")
                .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-key-0000000000000")));
  }

  @Test
  void setsDefensiveResponseHeadersAndCreatesNoSession() throws Exception {
    mockMvc
        .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("X-Frame-Options", "DENY"))
        .andExpect(header().string("Referrer-Policy", "no-referrer"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
        .andExpect(result -> {
          if (result.getRequest().getSession(false) != null) {
            throw new AssertionError("The API must not create an HTTP session");
          }
        });
  }

  private static MockHttpServletRequestBuilder jsonPost(String path) {
    return post(path).contentType(MediaType.APPLICATION_JSON).content(TestData.TRIAGE_JSON);
  }

  private static ResultActions expectUnauthenticated(ResultActions result) throws Exception {
    return result
        .andExpect(status().isUnauthorized())
        .andExpect(
            header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"cmg-bedrock-service\""))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:cmg:problem:unauthenticated"))
        .andExpect(jsonPath("$.title").value("Authentication required"))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.correlationId").isNotEmpty())
        .andExpect(header().exists(CorrelationIdFilter.HEADER));
  }

  private static ResultActions expectForbidden(ResultActions result) throws Exception {
    return result
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:cmg:problem:forbidden"))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.correlationId").isNotEmpty());
  }
}
