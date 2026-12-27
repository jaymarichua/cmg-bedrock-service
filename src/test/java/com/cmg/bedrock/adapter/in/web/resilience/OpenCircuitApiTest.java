package com.cmg.bedrock.adapter.in.web.resilience;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static com.cmg.bedrock.support.ApiRequests.opsGet;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cmg.bedrock.support.ApiIntegrationTest;
import com.cmg.bedrock.support.TestData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@ApiIntegrationTest
@SpringBootTest(
    properties = {
      "cmg.bedrock.mock.failure-rate=1.0",
      "cmg.bedrock.mock.failure-type=UNAVAILABLE",
      "cmg.bedrock.resilience.max-attempts=1",
      "cmg.bedrock.resilience.circuit-breaker.sliding-window-size=4",
      "cmg.bedrock.resilience.circuit-breaker.minimum-calls=4",
      "cmg.bedrock.resilience.circuit-breaker.open-duration=5m"
    })
class OpenCircuitApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void failsFastOnceTheCircuitIsOpenAndHealthStaysUp() throws Exception {
    for (int i = 0; i < 4; i++) {
      mockMvc
          .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.meta.fallbackReason").value("MODEL_UNAVAILABLE"));
    }

    mockMvc
        .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.meta.source").value("FALLBACK"))
        .andExpect(jsonPath("$.meta.fallbackReason").value("CIRCUIT_OPEN"));

    mockMvc
        .perform(opsGet("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components.bedrock.details.circuitBreaker").value("OPEN"));
  }
}
