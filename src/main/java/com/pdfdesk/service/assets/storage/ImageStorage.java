package com.pdfdesk.service.assets.storage;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.Tag;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The private image bucket. The only class that talks to S3. */
@Component
@Slf4j
public class ImageStorage {
  private static final int DELETE_CHUNK = 1000;

  // The bucket's lifecycle rule deletes objects that still have this tag after a day.
  private static final String PENDING_TAG =
      "<Tagging><TagSet><Tag><Key>status</Key><Value>pending</Value></Tag></TagSet></Tagging>";

  private final S3Client s3;
  private final S3Presigner presigner;
  private final String bucket;
  private final URI publicEndpoint;

  public ImageStorage(
      S3Client s3,
      S3Presigner presigner,
      @Value("${storage.s3.bucket}") String bucket,
      @Value("${storage.s3.public-endpoint:}") String publicEndpoint) {
    this.s3 = s3;
    this.presigner = presigner;
    this.bucket = bucket;
    this.publicEndpoint = publicEndpoint.isBlank() ? null : URI.create(publicEndpoint);
  }

  /** A form that can only store this key, with this type, up to {@code maxBytes}. */
  public PostForm presignUpload(String key, String contentType, long maxBytes, Instant expiresAt) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("key", key);
    fields.put("Content-Type", contentType);
    // Forms use "tagging"; S3 ignores the header's name, "x-amz-tagging", here.
    fields.put("tagging", PENDING_TAG);
    fields.put("x-amz-server-side-encryption", "AES256");

    var config = s3.serviceClientConfiguration();
    var credentials = config.credentialsProvider().resolveIdentity().join();
    return new PostForm(
        bucketUrl(),
        S3PostPolicySigner.sign(
            bucket, fields, maxBytes, credentials, config.region().id(), Instant.now(), expiresAt));
  }

  private String bucketUrl() {
    String key = "k";
    String url =
        s3.utilities()
            .getUrl(r -> r.bucket(bucket).key(key).endpoint(publicEndpoint))
            .toExternalForm();
    return url.substring(0, url.length() - key.length());
  }

  public Optional<StoredObject> find(String key) {
    try {
      HeadObjectResponse head = s3.headObject(r -> r.bucket(bucket).key(key));
      return Optional.of(new StoredObject(head.contentLength(), head.contentType()));
    } catch (S3Exception ex) {
      if (ex.statusCode() == 404) {
        return Optional.empty();
      }
      if (ex.statusCode() == 403) {
        // S3's answer for a missing key when the role can't list the bucket, which ours can't.
        log.warn("S3 answered 403 to HeadObject: missing object, or missing s3:GetObject");
        return Optional.empty();
      }
      throw ex;
    }
  }

  /** At most the first {@code length} bytes. */
  public byte[] readStart(String key, int length) {
    return s3.getObjectAsBytes(r -> r.bucket(bucket).key(key).range("bytes=0-" + (length - 1)))
        .asByteArray();
  }

  /** Takes the object out of reach of the lifecycle rule. */
  public void markReady(String key) {
    Tag ready = Tag.builder().key("status").value("ready").build();
    s3.putObjectTagging(r -> r.bucket(bucket).key(key).tagging(t -> t.tagSet(ready)));
  }

  /** Missing keys are fine. Throws when S3 couldn't delete one of them. */
  public void delete(List<String> keys) {
    for (int from = 0; from < keys.size(); from += DELETE_CHUNK) {
      List<ObjectIdentifier> objects =
          keys.subList(from, Math.min(from + DELETE_CHUNK, keys.size())).stream()
              .map(key -> ObjectIdentifier.builder().key(key).build())
              .toList();
      DeleteObjectsResponse response =
          s3.deleteObjects(r -> r.bucket(bucket).delete(d -> d.objects(objects).quiet(true)));
      if (!response.errors().isEmpty()) {
        throw new IllegalStateException(
            "S3 kept %d of %d objects: %s"
                .formatted(
                    response.errors().size(), objects.size(), response.errors().get(0).code()));
      }
    }
  }

  public String presignGet(String key, String contentType, Duration ttl) {
    return presigner
        .presignGetObject(
            p ->
                p.signatureDuration(ttl)
                    .getObjectRequest(
                        r ->
                            r.bucket(bucket)
                                .key(key)
                                .responseContentType(contentType)
                                .responseContentDisposition("inline")))
        .url()
        .toExternalForm();
  }
}
