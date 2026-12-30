package com.cmg.bedrock.adapter.in.web.resilience;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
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
      "cmg.bedrock.mock.failure-type=MALFORMED_OUTPUT",
      "cmg.bedrock.resilience.max-attempts=1"
    })
class InvalidModelOutputApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void rejectsTheOutputAndFallsBack() throws Exception {
    mockMvc
        .perform(analystPost(TestData.COMMENTARY_PATH, TestData.COMMENTARY_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.meta.source").value("FALLBACK"))
        .andExpect(jsonPath("$.meta.fallbackReason").value("INVALID_MODEL_OUTPUT"))
        .andExpect(jsonPath("$.result.keyPoints[0]").value("10y UST sold off 6bp after payrolls."));
  }
}
