package com.pdfdesk.service.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

@Configuration
public class DynamoDBConfig {

  /** The SDK version in pom.xml doesn't read AWS_ENDPOINT_URL_DYNAMODB itself. */
  @Bean
  public DynamoDbClient dynamoDbClient(@Value("${AWS_ENDPOINT_URL_DYNAMODB:}") String endpoint) {
    DynamoDbClientBuilder builder = DynamoDbClient.builder();
    if (!endpoint.isBlank()) {
      builder.endpointOverride(URI.create(endpoint));
    }
    return builder.build();
  }

  @Bean
  public DynamoDbEnhancedClient enhancedClient(DynamoDbClient dynamoDbClient) {
    return DynamoDbEnhancedClient.builder().dynamoDbClient(dynamoDbClient).build();
  }
}
