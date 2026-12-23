package com.cmg.bedrock.adapter.in.web;

import com.cmg.bedrock.application.json.StrictJson;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Completes the strict request binding configured in {@code application.yml} with the one rule that
 * has no property: a JSON number or boolean is not accepted where a string is expected.
 */
@Configuration(proxyBeanMethods = false)
public class StrictJsonBindingConfiguration {

  @Bean
  Jackson2ObjectMapperBuilderCustomizer rejectScalarsForStringFields() {
    return builder ->
        builder.postConfigurer(mapper ->
            StrictJson.rejectScalarsAsText(mapper.coercionConfigFor(LogicalType.Textual)));
  }
}
