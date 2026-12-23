package com.cmg.bedrock.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Request builders for the API integration tests. */
public final class ApiRequests {

  private ApiRequests() {}

  /** A JSON POST authenticated as the test client holding the ANALYST role. */
  public static MockHttpServletRequestBuilder analystPost(String path, String json) {
    return post(path)
        .header(HttpHeaders.AUTHORIZATION, bearer(TestData.ANALYST_KEY))
        .contentType(MediaType.APPLICATION_JSON)
        .content(json);
  }

  /** A GET authenticated as the test client holding the OPS role. */
  public static MockHttpServletRequestBuilder opsGet(String path) {
    return get(path).header(HttpHeaders.AUTHORIZATION, bearer(TestData.OPS_KEY));
  }

  public static String bearer(String key) {
    return "Bearer " + key;
  }
}
