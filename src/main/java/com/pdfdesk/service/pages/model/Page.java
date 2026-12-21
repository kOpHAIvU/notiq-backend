package com.pdfdesk.service.pages.model;

import lombok.Data;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

/** Page metadata. The body lives in {@code page_contents} so tree queries never read documents. */
@Data
@DynamoDbBean
public class Page {
  /** Stored as {@code parentId} of top-level pages, because a GSI key can't be null. */
  public static final String ROOT = "ROOT";

  public static final String BY_PARENT = "byParent";
  public static final String BY_OWNER_UPDATED = "byOwnerUpdated";
  public static final String BY_OWNER_TRASHED = "byOwnerTrashed";
  public static final String BY_OWNER_FAVORITE = "byOwnerFavorite";

  private String id;
  private String ownerId;
  private String parentId;
  private String ownerParent;
  private String position;
  private String title;
  private String titleSearch;
  private PageIcon icon;
  private String coverAssetId;

  /** When the page was last duplicated: the copy shows the images uploaded before that too. */
  private String assetsSharedAt;

  private Boolean isFavorite;
  private String favoritedAt;
  private Boolean hasChildren;
  private Boolean fullWidth;
  private String trashedAt;
  private String trashedRootId;
  private String lastOpenedAt;
  private String createdAt;
  private String updatedAt;

  public static String ownerParentKey(String ownerId, String parentId) {
    return ownerId + "#" + parentId;
  }

  /** True when this is the page the user trashed, not a descendant that went with it. */
  public static boolean isTrashedRoot(Page page) {
    return page.trashedAt != null && page.id.equals(page.trashedRootId);
  }

  @DynamoDbPartitionKey
  public String getId() {
    return id;
  }

  @DynamoDbSecondaryPartitionKey(
      indexNames = {BY_OWNER_UPDATED, BY_OWNER_TRASHED, BY_OWNER_FAVORITE})
  public String getOwnerId() {
    return ownerId;
  }

  @DynamoDbSecondaryPartitionKey(indexNames = BY_PARENT)
  public String getOwnerParent() {
    return ownerParent;
  }

  @DynamoDbSecondarySortKey(indexNames = BY_PARENT)
  public String getPosition() {
    return position;
  }

  @DynamoDbSecondarySortKey(indexNames = BY_OWNER_UPDATED)
  public String getUpdatedAt() {
    return updatedAt;
  }

  @DynamoDbSecondarySortKey(indexNames = BY_OWNER_TRASHED)
  public String getTrashedAt() {
    return trashedAt;
  }

  @DynamoDbSecondarySortKey(indexNames = BY_OWNER_FAVORITE)
  public String getFavoritedAt() {
    return favoritedAt;
  }
}
