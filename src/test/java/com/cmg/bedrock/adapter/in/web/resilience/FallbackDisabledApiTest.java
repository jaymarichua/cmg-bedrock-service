package com.cmg.bedrock.adapter.in.web.resilience;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cmg.bedrock.support.ApiIntegrationTest;
import com.cmg.bedrock.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

@ApiIntegrationTest
@SpringBootTest(
    properties = {
      "cmg.ai.fallback-enabled=false",
      "cmg.bedrock.mock.failure-rate=1.0",
      "cmg.bedrock.mock.failure-type=UNAVAILABLE",
      "cmg.bedrock.resilience.max-attempts=1"
    })
class FallbackDisabledApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void returnsServiceUnavailableAsAProblemDocument() throws Exception {
    mockMvc
        .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
        .andExpect(jsonPath("$.type").value("urn:cmg:problem:ai-unavailable"))
        .andExpect(jsonPath("$.title").value("AI workflow temporarily unavailable"))
        .andExpect(jsonPath("$.status").value(503))
        .andExpect(jsonPath("$.reason").value("MODEL_UNAVAILABLE"))
        .andExpect(jsonPath("$.correlationId").isNotEmpty())
        .andExpect(jsonPath("$.detail").value(containsString("market-event-triage")));
  }
}
