package com.pdfdesk.service.config;

import graphql.scalars.ExtendedScalars;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;

@Configuration
public class GraphQlScalarConfig {

  @Bean
  public RuntimeWiringConfigurer scalars() {
    return wiring -> wiring.scalar(ExtendedScalars.Json);
  }
}
