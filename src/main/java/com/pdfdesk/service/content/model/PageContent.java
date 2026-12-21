package com.pdfdesk.service.content.model;

import java.nio.charset.StandardCharsets;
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
    return of(pageId, ownerId, 0, Gzip.compress(EMPTY_DOCUMENT), EMPTY_DOCUMENT.length, now);
  }

  /**
   * @param sizeBytes size of the JSON before it was compressed
   */
  public static PageContent of(
      String pageId, String ownerId, int version, byte[] gzippedBlocks, int sizeBytes, String now) {
    PageContent content = new PageContent();
    content.pageId = pageId;
    content.ownerId = ownerId;
    content.version = version;
    content.blocks = SdkBytes.fromByteArray(gzippedBlocks);
    content.schemaVersion = CURRENT_SCHEMA_VERSION;
    content.sizeBytes = sizeBytes;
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
}
