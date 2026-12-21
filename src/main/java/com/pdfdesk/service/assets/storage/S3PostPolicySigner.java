package com.pdfdesk.service.assets.storage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;
import software.amazon.awssdk.identity.spi.AwsSessionCredentialsIdentity;

/**
 * Signs S3 POST policies (Signature Version 4), which the AWS SDK for Java v2 can't do. A POST
 * policy is the only presigned upload where S3 itself enforces a maximum size.
 */
final class S3PostPolicySigner {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

  private S3PostPolicySigner() {}

  /**
   * @param fields form fields that the upload must send exactly as given
   * @return all the form fields to send before the file
   */
  static Map<String, String> sign(
      String bucket,
      Map<String, String> fields,
      long maxBytes,
      AwsCredentialsIdentity credentials,
      String region,
      Instant now,
      Instant expiresAt) {
    String timestamp = TIMESTAMP.format(now);
    String date = timestamp.substring(0, 8);
    Map<String, String> form = new LinkedHashMap<>(fields);
    form.put("x-amz-algorithm", "AWS4-HMAC-SHA256");
    form.put(
        "x-amz-credential",
        String.join("/", credentials.accessKeyId(), date, region, "s3", "aws4_request"));
    form.put("x-amz-date", timestamp);
    if (credentials instanceof AwsSessionCredentialsIdentity session) {
      form.put("x-amz-security-token", session.sessionToken());
    }

    List<Object> conditions = new ArrayList<>();
    conditions.add(Map.of("bucket", bucket));
    form.forEach((name, value) -> conditions.add(Map.of(name, value)));
    conditions.add(List.of("content-length-range", 1, maxBytes));
    String policy = encode(expiresAt, conditions);

    form.put("policy", policy);
    form.put("x-amz-signature", signature(policy, credentials.secretAccessKey(), date, region));
    return form;
  }

  private static String encode(Instant expiresAt, List<Object> conditions) {
    String expiration = expiresAt.truncatedTo(ChronoUnit.SECONDS).toString();
    try {
      return Base64.getEncoder()
          .encodeToString(
              JSON.writeValueAsBytes(Map.of("expiration", expiration, "conditions", conditions)));
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Can't write the upload policy", ex);
    }
  }

  static String signature(String base64Policy, String secretKey, String date, String region) {
    byte[] key = ("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8);
    for (String part : List.of(date, region, "s3", "aws4_request", base64Policy)) {
      key = hmac(key, part);
    }
    return HexFormat.of().formatHex(key);
  }

  private static byte[] hmac(byte[] key, String data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("HmacSHA256 is not available", ex);
    }
  }
}
