package com.pdfdesk.service.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration
public class S3Config {

  @Bean
  public S3Client s3Client(
      @Value("${storage.s3.endpoint:}") String endpoint,
      @Value("${storage.s3.force-path-style:false}") boolean forcePathStyle) {
    S3ClientBuilder builder = S3Client.builder().forcePathStyle(forcePathStyle);
    if (!endpoint.isBlank()) {
      builder.endpointOverride(URI.create(endpoint));
    }
    return builder.build();
  }

  /** Signs for the host the browser uses, because the host is part of the signature. */
  @Bean
  public S3Presigner s3Presigner(
      @Value("${storage.s3.endpoint:}") String endpoint,
      @Value("${storage.s3.public-endpoint:}") String publicEndpoint,
      @Value("${storage.s3.force-path-style:false}") boolean forcePathStyle) {
    S3Presigner.Builder builder =
        S3Presigner.builder()
            .serviceConfiguration(
                S3Configuration.builder().pathStyleAccessEnabled(forcePathStyle).build());
    String host = publicEndpoint.isBlank() ? endpoint : publicEndpoint;
    if (!host.isBlank()) {
      builder.endpointOverride(URI.create(host));
    }
    return builder.build();
  }
}
