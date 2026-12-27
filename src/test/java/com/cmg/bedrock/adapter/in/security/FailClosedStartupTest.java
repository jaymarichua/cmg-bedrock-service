package com.cmg.bedrock.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.cmg.bedrock.CmgBedrockServiceApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class FailClosedStartupTest {

  @Test
  void refusesToStartWhenNoAnalystKeyIsConfigured() {
    try {
      start("").close();
      throw new AssertionError("Application started without an ANALYST API key");
    } catch (RuntimeException failure) {
      assertThat(rootMessage(failure)).contains("CMG_API_KEY");
    }
  }

  @Test
  void startsWhenAnAnalystKeyIsConfigured() {
    try (ConfigurableApplicationContext context = start("startup-test-key-00000001")) {
      assertThat(context.isActive()).isTrue();
      assertThat(context.getBean(ApiClientRegistry.class).authenticate("startup-test-key-00000001"))
          .isPresent();
    }
  }

  /**
   * Command-line arguments outrank {@code application-test.yml}, so this test controls the only
   * keys the context sees.
   */
  private static ConfigurableApplicationContext start(String apiKey) {
    return new SpringApplicationBuilder(CmgBedrockServiceApplication.class)
        .web(WebApplicationType.NONE)
        .profiles("test")
        .run(
            "--cmg.security.clients[0].id=analyst",
            "--cmg.security.clients[0].api-key=" + apiKey,
            "--cmg.security.clients[0].roles=ANALYST",
            "--cmg.security.clients[1].id=ops",
            "--cmg.security.clients[1].api-key=",
            "--cmg.security.clients[1].roles=OPS",
            "--spring.main.banner-mode=off");
  }

  private static String rootMessage(Throwable failure) {
    Throwable current = failure;
    StringBuilder messages = new StringBuilder();
    while (current != null) {
      if (current.getMessage() != null) {
        messages.append(current.getMessage()).append('\n');
      }
      current = current.getCause();
    }
    return messages.toString();
  }
}
