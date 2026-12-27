package com.cmg.bedrock.adapter.in.web;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static com.cmg.bedrock.support.ApiRequests.opsGet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cmg.bedrock.support.ApiIntegrationTest;
import com.cmg.bedrock.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@ApiIntegrationTest
class ObservabilityApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void publishesWorkflowBedrockAndGuardrailMetrics() throws Exception {
    String sensitive =
        """
        {"desk": "RATES-LDN", "businessDate": "2026-12-22", "entries": [
          {"recordedAt": "2026-12-22T09:00:00Z", "text": "Call j.smith@example.com about the axe."}]}
        """;
    mockMvc.perform(analystPost(TestData.COMMENTARY_PATH, sensitive)).andExpect(status().isOk());

    String metrics =
        mockMvc
            .perform(opsGet("/actuator/prometheus"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(metrics)
        .contains("cmg_ai_workflow_duration_seconds")
        .contains("workflow=\"commentary-summary\"")
        .contains("source=\"model\"")
        .contains("cmg_bedrock_call_duration_seconds")
        .contains("mode=\"mock\"")
        .contains("outcome=\"success\"")
        .contains("cmg_bedrock_tokens_total")
        .contains("cmg_guardrail_redactions_total")
        .contains("type=\"email\"")
        .contains("http_server_requests_seconds")
        .contains("resilience4j_circuitbreaker_state");
  }

  @Test
  void publishesRequestLatencyForTheWorkflowEndpoints() throws Exception {
    mockMvc
        .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            opsGet("/actuator/metrics/http.server.requests")
                .param("tag", "uri:/api/v1/market-events/triage"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("http.server.requests"))
        .andExpect(jsonPath("$.measurements[?(@.statistic=='COUNT')].value").isNotEmpty());
  }

  @Test
  void openApiDocumentDescribesTheWorkflowEndpointsAndSecuritySchemes() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.info.title").value("CMG Bedrock Service"))
        .andExpect(jsonPath("$.paths['/api/v1/commentary/summaries'].post").exists())
        .andExpect(jsonPath("$.paths['/api/v1/risk/limit-breaches/explanations'].post").exists())
        .andExpect(jsonPath("$.paths['/api/v1/market-events/triage'].post").exists())
        .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
        .andExpect(jsonPath("$.components.securitySchemes.apiKeyAuth.name").value("X-API-Key"));
  }

  @Test
  void buildInfoIsAvailableToOps() throws Exception {
    mockMvc
        .perform(opsGet("/actuator/info"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.build.artifact").value("cmg-bedrock-service"))
        .andExpect(content().string(containsString("0.1.0")));
  }
}
