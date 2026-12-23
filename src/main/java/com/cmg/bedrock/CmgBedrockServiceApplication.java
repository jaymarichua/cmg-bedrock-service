package com.cmg.bedrock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the Capital Markets AI workflow service.
 *
 * <p>The default in-memory user is excluded: the only way in is an API key (see {@code
 * SecurityConfiguration}), and no generated password should ever appear in the logs.
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class CmgBedrockServiceApplication {

  public static void main(String[] args) {
    SpringApplication.run(CmgBedrockServiceApplication.class, args);
  }
}
