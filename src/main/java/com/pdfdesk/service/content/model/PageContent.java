package com.pdfdesk.service.content.model;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import lombok.Data;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/** The document of one page: BlockNote {@code Block[]} JSON, gzipped. */
@Data
@DynamoDbBean
public class PageContent {
  private static final int CURRENT_SCHEMA_VERSION = 1;
  private static final byte[] EMPTY_DOCUMENT = "[]".getBytes(StandardCharsets.UTF_8);

  private String pageId;
  private String ownerId;
  private Integer version;
  private SdkBytes blocks;
  private Integer schemaVersion;
  private Integer sizeBytes;
  private String updatedAt;

  @DynamoDbPartitionKey
  public String getPageId() {
    return pageId;
  }

  public static PageContent empty(String pageId, String ownerId, String now) {
    PageContent content = new PageContent();
    content.pageId = pageId;
    content.ownerId = ownerId;
    content.version = 0;
    content.blocks = SdkBytes.fromByteArray(gzip(EMPTY_DOCUMENT));
    content.schemaVersion = CURRENT_SCHEMA_VERSION;
    content.sizeBytes = EMPTY_DOCUMENT.length;
    content.updatedAt = now;
    return content;
  }

  /** The same document as the first version of another page. */
  public PageContent copyFor(String newPageId, String now) {
    PageContent copy = empty(newPageId, ownerId, now);
    copy.blocks = blocks;
    copy.schemaVersion = schemaVersion;
    copy.sizeBytes = sizeBytes;
    return copy;
  }

  private static byte[] gzip(byte[] bytes) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
      gzip.write(bytes);
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
    return out.toByteArray();
  }
}
