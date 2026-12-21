package com.pdfdesk.service.assets.model;

import lombok.Data;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

/** An uploaded image. The bytes are in S3 under {@code key}. */
@Data
@DynamoDbBean
public class Asset {
  public static final String BY_PAGE = "byPage";
  public static final String BY_STATUS_CREATED = "byStatusCreated";

  private String id;
  private String ownerId;
  private String pageId;
  private AssetPurpose purpose;
  private String key;
  private String fileName;
  private String contentType;
  private Long size;
  private Integer width;
  private Integer height;
  private AssetStatus status;
  private String pendingSince;
  private String createdAt;

  @DynamoDbPartitionKey
  public String getId() {
    return id;
  }

  @DynamoDbSecondaryPartitionKey(indexNames = BY_PAGE)
  public String getPageId() {
    return pageId;
  }

  @DynamoDbSecondaryPartitionKey(indexNames = BY_STATUS_CREATED)
  public AssetStatus getStatus() {
    return status;
  }

  /** Removed once the asset is ready, which takes it out of {@link #BY_STATUS_CREATED}. */
  @DynamoDbSecondarySortKey(indexNames = BY_STATUS_CREATED)
  public String getPendingSince() {
    return pendingSince;
  }
}
