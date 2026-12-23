package com.cmg.bedrock.adapter.in.web;

import static com.cmg.bedrock.support.ApiRequests.analystPost;
import static com.cmg.bedrock.support.ApiRequests.bearer;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cmg.bedrock.support.ApiIntegrationTest;
import com.cmg.bedrock.support.TestData;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Every rejected request must produce an RFC 7807 problem document and never reach a model. */
@ApiIntegrationTest
class RequestValidationApiTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void reportsEveryInvalidFieldOfACommentaryRequest() throws Exception {
    String invalid =
        """
        {"desk": "rates", "businessDate": null, "maxKeyPoints": 11,
         "entries": [{"recordedAt": null, "text": "   "}]}
        """;

    expectProblem(
            mockMvc.perform(
                analystPost(TestData.COMMENTARY_PATH, invalid)
                    .header(CorrelationIdFilter.HEADER, "validation-test-0001")),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(jsonPath("$.detail").value("The request body has 5 invalid fields."))
        .andExpect(jsonPath("$.instance").value(TestData.COMMENTARY_PATH))
        .andExpect(jsonPath("$.correlationId").value("validation-test-0001"))
        .andExpect(
            jsonPath("$.errors[*].field")
                .value(
                    contains(
                        "businessDate",
                        "desk",
                        "entries[0].recordedAt",
                        "entries[0].text",
                        "maxKeyPoints")))
        .andExpect(
            jsonPath("$.errors[1].message")
                .value("must be an upper-case desk code such as RATES-LDN"))
        .andExpect(jsonPath("$.errors[3].message").value("must not be blank"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          no entries             | "entries": []                                                      | entries
          null entry             | "entries": [null]                                                  | entries[0]
          missing entries        | "desk": "RATES-LDN"                                                | entries
          key points below range | "entries": [{"recordedAt":"2026-12-22T09:00:00Z","text":"x"}], "maxKeyPoints": 0 | maxKeyPoints
          desk too long          | "entries": [{"recordedAt":"2026-12-22T09:00:00Z","text":"x"}], "desk": "ABCDEFGHIJKLMNOPQRSTUVWXYZ" | desk
          """)
  void rejectsInvalidCommentaryRequests(String scenario, String fragment, String field)
      throws Exception {
    String body =
        "{\"desk\": \"RATES-LDN\", \"businessDate\": \"2026-12-22\", %s}".formatted(fragment);
    if (fragment.startsWith("\"desk\"") || fragment.contains("\"desk\": \"ABC")) {
      body = "{\"businessDate\": \"2026-12-22\", %s}".formatted(fragment);
    }

    expectProblem(
            mockMvc.perform(analystPost(TestData.COMMENTARY_PATH, body)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(jsonPath("$.errors[*].field").value(hasItem(field)));
  }

  @Test
  void rejectsOversizedCommentaryTextAndTooManyEntries() throws Exception {
    String longText = "x".repeat(2001);
    String entry = "{\"recordedAt\":\"2026-12-22T09:00:00Z\",\"text\":\"ok\"}";
    String tooLong =
        "{\"desk\":\"RATES-LDN\",\"businessDate\":\"2026-12-22\",\"entries\":"
            + "[{\"recordedAt\":\"2026-12-22T09:00:00Z\",\"text\":\""
            + longText
            + "\"}]}";
    String tooMany =
        "{\"desk\":\"RATES-LDN\",\"businessDate\":\"2026-12-22\",\"entries\":["
            + String.join(",", Collections.nCopies(51, entry))
            + "]}";

    expectProblem(
            mockMvc.perform(analystPost(TestData.COMMENTARY_PATH, tooLong)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(jsonPath("$.errors[0].field").value("entries[0].text"))
        .andExpect(content().string(not(containsString(longText))));
    expectProblem(
            mockMvc.perform(analystPost(TestData.COMMENTARY_PATH, tooMany)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(jsonPath("$.errors[0].field").value("entries"));
  }

  @Test
  void reportsEveryInvalidFieldOfALimitBreachRequest() throws Exception {
    String invalid =
        """
        {"limitId": "", "limitType": "VAR", "desk": "RATES-LDN", "currency": "usd",
         "limitValue": 0, "observedValue": -1, "observedAt": "2026-12-22T16:30:00Z",
         "contributors": [{"instrument": "UST 10Y", "exposure": null}],
         "context": "ok"}
        """;

    expectProblem(
            mockMvc.perform(analystPost(TestData.LIMIT_BREACH_PATH, invalid)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(
            jsonPath("$.errors[*].field")
                .value(
                    contains(
                        "contributors[0].exposure",
                        "currency",
                        "limitId",
                        "limitValue",
                        "observedValue")))
        .andExpect(
            jsonPath("$.errors[1].message").value("must be an ISO 4217 currency code such as USD"));
  }

  @Test
  void rejectsLimitValuesWithExcessivePrecision() throws Exception {
    String invalid = TestData.LIMIT_BREACH_JSON.replace("5000000,", "5000000.123456,");

    expectProblem(
            mockMvc.perform(analystPost(TestData.LIMIT_BREACH_PATH, invalid)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(jsonPath("$.errors[0].field").value("limitValue"));
  }

  @Test
  void reportsEveryInvalidFieldOfATriageRequest() throws Exception {
    String invalid =
        """
        {"headline": "", "source": "bad|source", "publishedAt": null,
         "watchlist": ["EURUSD", "not valid!"]}
        """;

    expectProblem(
            mockMvc.perform(analystPost(TestData.TRIAGE_PATH, invalid)),
            400,
            "validation-failed",
            "Request validation failed")
        .andExpect(
            jsonPath("$.errors[*].field")
                .value(contains("headline", "publishedAt", "source", "watchlist[1]")));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          unknown property       | {"desk":"RATES-LDN","surprise":true}              | Unknown property 'surprise'.
          unknown enum value     | {"limitType":"GAMMA"}                             | Invalid value for 'limitType'.
          bad date               | {"businessDate":"22/12/2026"}                     | Invalid value for 'businessDate'.
          bad timestamp          | {"observedAt":"yesterday"}                        | Invalid value for 'observedAt'.
          number for string      | {"desk":42}                                       | Invalid value for 'desk'.
          string for number      | {"limitValue":"5000000"}                          | Missing value or wrong type for 'limitValue'.
          fraction for integer   | {"maxKeyPoints":2.5}                              | Invalid value for 'maxKeyPoints'.
          number for enum        | {"limitType":1}                                   | Invalid value for 'limitType'.
          object for array       | {"entries":{}}                                    | Missing value or wrong type for 'entries'.
          nested wrong type      | {"entries":[{"text":["a"]}]}                      | Missing value or wrong type for 'entries[0].text'.
          truncated JSON         | {"desk":                                          | The request body is not well-formed JSON.
          not JSON at all        | desk=RATES-LDN                                    | The request body is not well-formed JSON.
          trailing content       | {} {}                                             | The request body must be a single JSON object.
          array instead of object| [1, 2]                                            | The request body must be a single JSON object.
          """)
  void rejectsBodiesThatDoNotBindStrictly(String scenario, String body, String detail)
      throws Exception {
    String path =
        body.contains("limit") || body.contains("observedAt")
            ? TestData.LIMIT_BREACH_PATH
            : TestData.COMMENTARY_PATH;

    expectProblem(
            mockMvc.perform(analystPost(path, body)), 400, "malformed-request", "Malformed request")
        .andExpect(jsonPath("$.detail").value(detail))
        .andExpect(jsonPath("$.errors").doesNotExist());
  }

  @Test
  void rejectsAnEmptyBody() throws Exception {
    expectProblem(
            mockMvc.perform(analystPost(TestData.TRIAGE_PATH, "")),
            400,
            "malformed-request",
            "Malformed request")
        .andExpect(jsonPath("$.detail").value("The request body is missing or unreadable."));
  }

  @Test
  void doesNotEchoRequestContentInMalformedRequestProblems() throws Exception {
    String body = "{\"desk\":\"RATES-LDN\",\"businessDate\":\"secret-client-name-4711\"}";

    mockMvc
        .perform(analystPost(TestData.COMMENTARY_PATH, body))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(not(containsString("secret-client-name-4711"))))
        .andExpect(content().string(not(containsString("com.fasterxml"))))
        .andExpect(content().string(not(containsString("java."))));
  }

  @Test
  void rejectsUnsupportedContentTypes() throws Exception {
    expectProblem(
        mockMvc.perform(
            post(TestData.COMMENTARY_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY))
                .contentType(MediaType.TEXT_PLAIN)
                .content("desk=RATES-LDN")),
        415,
        "unsupported-media-type",
        "Unsupported media type");
  }

  @Test
  void rejectsUnsupportedMethods() throws Exception {
    expectProblem(
            mockMvc.perform(
                get(TestData.COMMENTARY_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY))),
            405,
            "method-not-allowed",
            "Method not allowed")
        .andExpect(header().string(HttpHeaders.ALLOW, "POST"));
  }

  @Test
  void rejectsUnacceptableResponseTypes() throws Exception {
    expectProblem(
        mockMvc.perform(
            analystPost(TestData.TRIAGE_PATH, TestData.TRIAGE_JSON).accept(MediaType.TEXT_HTML)),
        406,
        "not-acceptable",
        "Not acceptable");
  }

  @Test
  void returnsNotFoundForUnknownApiPaths() throws Exception {
    expectProblem(
        mockMvc.perform(analystPost("/api/v1/unknown", "{}")),
        404,
        "not-found",
        "Resource not found");
  }

  private static ResultActions expectProblem(
      ResultActions result, int status, String type, String title) throws Exception {
    return result
        .andExpect(status().is(status))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.type").value("urn:cmg:problem:" + type))
        .andExpect(jsonPath("$.title").value(title))
        .andExpect(jsonPath("$.status").value(status))
        .andExpect(jsonPath("$.correlationId").isNotEmpty())
        .andExpect(jsonPath("$.timestamp").isNotEmpty())
        .andExpect(header().exists(CorrelationIdFilter.HEADER));
  }
}
