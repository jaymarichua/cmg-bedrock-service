package com.cmg.bedrock.adapter.in.web.resilience;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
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
      "cmg.bedrock.mock.failure-type=THROTTLING",
      "cmg.bedrock.resilience.max-attempts=1"
    })
class ThrottledModelFallbackApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void servesARuleBasedFallbackAndSaysSo() throws Exception {
    mockMvc
        .perform(analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.meta.source").value("FALLBACK"))
        .andExpect(jsonPath("$.meta.fallbackReason").value("MODEL_THROTTLED"))
        .andExpect(jsonPath("$.meta.modelId").doesNotExist())
        .andExpect(jsonPath("$.meta.usage").doesNotExist())
        .andExpect(jsonPath("$.result.category").value("CREDIT"))
        .andExpect(jsonPath("$.result.urgency").value("HIGH"))
        .andExpect(jsonPath("$.result.confidence").value(0.3))
        .andExpect(jsonPath("$.result.rationale").value(startsWith("Rule-based keyword triage")))
        .andExpect(jsonPath("$.result.affectedInstruments[0]").value("ACME 5.25 2031"));
  }

  @Test
  void limitBreachFallbackStillReportsTheRuleBasedAssessment() throws Exception {
    mockMvc
        .perform(analystPost(TestData.LIMIT_BREACH_PATH, TestData.LIMIT_BREACH_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.meta.source").value("FALLBACK"))
        .andExpect(jsonPath("$.meta.fallbackReason").value("MODEL_THROTTLED"))
        .andExpect(jsonPath("$.result.severity").value("MAJOR"))
        .andExpect(jsonPath("$.result.utilisationPct").value(118.00))
        .andExpect(jsonPath("$.result.excessAmount").value(900000))
        .andExpect(jsonPath("$.result.escalationRequired").value(true))
        .andExpect(jsonPath("$.result.summary").value(containsString("rule-based")));
  }

  @Test
  void commentaryFallbackIsAnExtractOfTheEntries() throws Exception {
    mockMvc
        .perform(analystPost(TestData.COMMENTARY_PATH, TestData.COMMENTARY_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.meta.source").value("FALLBACK"))
        .andExpect(
            jsonPath("$.result.headline").value(containsString("automated summary unavailable")))
        .andExpect(jsonPath("$.result.keyPoints[0]").value("10y UST sold off 6bp after payrolls."));
  }
}
