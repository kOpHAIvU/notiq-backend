package com.pdfdesk.service.assets.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Signing is offline, so these tests use the real SDK clients for it. */
@SuppressWarnings("unchecked")
class ImageStorageTest {
  private static final Instant EXPIRES = Instant.parse("2026-12-20T10:05:00.123Z");
  private static final AwsCredentials KEYS = AwsBasicCredentials.create("AKID", "secret");

  private static S3Client client(AwsCredentials credentials, String endpoint) {
    var builder =
        S3Client.builder()
            .region(Region.EU_WEST_1)
            .credentialsProvider(StaticCredentialsProvider.create(credentials));
    if (endpoint != null) {
      builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
    }
    return builder.build();
  }

  private static S3Presigner presigner() {
    return S3Presigner.builder()
        .region(Region.EU_WEST_1)
        .credentialsProvider(StaticCredentialsProvider.create(KEYS))
        .build();
  }

  private static PostForm upload(AwsCredentials credentials, String endpoint, String publicUrl) {
    return new ImageStorage(client(credentials, endpoint), presigner(), "bucket", publicUrl)
        .presignUpload("u/me/p/1/2.png", "image/png", 1234, EXPIRES);
  }

  private static JsonNode policy(PostForm form) throws Exception {
    return new ObjectMapper().readTree(Base64.getDecoder().decode(form.fields().get("policy")));
  }

  @Test
  void thePolicyPinsEveryFieldAndTheSize() throws Exception {
    PostForm form = upload(KEYS, null, "");
    JsonNode policy = policy(form);

    Map<String, String> pinned = new TreeMap<>();
    policy
        .get("conditions")
        .forEach(
            condition ->
                condition
                    .fields()
                    .forEachRemaining(e -> pinned.put(e.getKey(), e.getValue().asText())));
    Map<String, String> expected = new TreeMap<>(form.fields());
    expected.remove("policy");
    expected.remove("x-amz-signature");
    expected.put("bucket", "bucket");
    assertThat(pinned).isEqualTo(expected);
    assertThat(policy.get("conditions").toString()).contains("[\"content-length-range\",1,1234]");
    assertThat(policy.get("expiration").asText()).isEqualTo("2026-12-20T10:05:00Z");
  }

  @Test
  void theFormStoresAPendingEncryptedImageOfThatType() {
    Map<String, String> fields = upload(KEYS, null, "").fields();

    assertThat(fields)
        .containsEntry("key", "u/me/p/1/2.png")
        .containsEntry("Content-Type", "image/png")
        .containsEntry("x-amz-server-side-encryption", "AES256")
        .containsEntry(
            "tagging",
            "<Tagging><TagSet><Tag><Key>status</Key><Value>pending</Value></Tag></TagSet></Tagging>")
        .doesNotContainKey("x-amz-security-token");
    assertThat(fields.get("x-amz-credential")).endsWith("/eu-west-1/s3/aws4_request");
  }

  @Test
  void temporaryCredentialsSendTheirToken() {
    AwsCredentials session = AwsSessionCredentials.create("AKID", "secret", "token");

    assertThat(upload(session, null, "").fields()).containsEntry("x-amz-security-token", "token");
  }

  @Test
  void theUploadUrlIsTheBucketOnTheHostTheBrowserUses() {
    String internal = "http://localstack:4566";

    assertThat(upload(KEYS, null, "").url())
        .isEqualTo("https://bucket.s3.eu-west-1.amazonaws.com/");
    assertThat(upload(KEYS, internal, "").url()).isEqualTo("http://localstack:4566/bucket/");
    assertThat(upload(KEYS, internal, "http://localhost:4566").url())
        .isEqualTo("http://localhost:4566/bucket/");
  }

  @Test
  void displayUrlsExpireAndForceTheStoredType() {
    ImageStorage storage = new ImageStorage(client(KEYS, null), presigner(), "bucket", "");

    assertThat(storage.presignGet("u/me/p/1/2.png", "image/png", Duration.ofHours(1)))
        .startsWith("https://bucket.s3.eu-west-1.amazonaws.com/u/me/p/1/2.png?")
        .contains("X-Amz-Expires=3600", "response-content-type=image%2Fpng")
        .contains("response-content-disposition=inline");
  }

  private static ImageStorage storage(S3Client s3) {
    return new ImageStorage(s3, presigner(), "bucket", "");
  }

  private static S3Client clientFailingHeadWith(int status) {
    S3Client s3 = mock(S3Client.class);
    when(s3.headObject(any(Consumer.class)))
        .thenThrow(S3Exception.builder().statusCode(status).build());
    return s3;
  }

  @Test
  void aMissingObjectIsEmptyEvenWhenTheRoleCannotListTheBucket() {
    assertThat(storage(clientFailingHeadWith(404)).find("k")).isEmpty();
    assertThat(storage(clientFailingHeadWith(403)).find("k")).isEmpty();
    ImageStorage broken = storage(clientFailingHeadWith(500));
    assertThatThrownBy(() -> broken.find("k")).isInstanceOf(S3Exception.class);
  }

  @Test
  void deleteSendsAtMost1000KeysAtATimeAndReportsWhatS3Kept() {
    S3Client s3 = mock(S3Client.class);
    when(s3.deleteObjects(any(Consumer.class))).thenReturn(DeleteObjectsResponse.builder().build());
    List<String> keys = IntStream.range(0, 1001).mapToObj(i -> "k" + i).toList();

    storage(s3).delete(keys);
    verify(s3, times(2)).deleteObjects(any(Consumer.class));

    when(s3.deleteObjects(any(Consumer.class)))
        .thenReturn(
            DeleteObjectsResponse.builder()
                .errors(S3Error.builder().key("k").code("AccessDenied").build())
                .build());
    assertThatThrownBy(() -> storage(s3).delete(List.of("k"))).hasMessageContaining("AccessDenied");
  }
}
