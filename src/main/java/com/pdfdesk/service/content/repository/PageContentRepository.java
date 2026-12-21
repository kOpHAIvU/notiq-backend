package com.pdfdesk.service.content.repository;

import com.pdfdesk.service.content.model.PageContent;
import java.util.Map;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ReturnValuesOnConditionCheckFailure;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;

@Repository
public class PageContentRepository {
  private static final TableSchema<PageContent> SCHEMA = TableSchema.fromBean(PageContent.class);

  private final DynamoDbTable<PageContent> table;

  public PageContentRepository(DynamoDbEnhancedClient enhancedClient) {
    this.table = enhancedClient.table("page_contents", SCHEMA);
  }

  public PageContent findByPageId(String pageId) {
    return table.getItem(
        r -> r.key(Key.builder().partitionValue(pageId).build()).consistentRead(true));
  }

  /** For a transaction that creates the page too. */
  public TransactWriteItem putItem(PageContent content) {
    return TransactWriteItem.builder()
        .put(p -> p.tableName(table.tableName()).item(SCHEMA.itemToMap(content, true)))
        .build();
  }

  /**
   * For a transaction that checks the page too. Replaces the document only if {@code
   * expectedVersion} is still stored; when it isn't, the cancellation reason holds the stored item.
   */
  public TransactWriteItem replaceItem(PageContent content, int expectedVersion) {
    return TransactWriteItem.builder()
        .update(
            u ->
                u.tableName(table.tableName())
                    .key(Map.of("pageId", AttributeValue.fromS(content.getPageId())))
                    .updateExpression(
                        "SET blocks = :blocks, version = :version, schemaVersion = :schemaVersion,"
                            + " sizeBytes = :sizeBytes, updatedAt = :updatedAt")
                    .conditionExpression("ownerId = :me AND version = :expected")
                    .expressionAttributeValues(
                        Map.of(
                            ":me", AttributeValue.fromS(content.getOwnerId()),
                            ":expected", number(expectedVersion),
                            ":blocks", AttributeValue.fromB(content.getBlocks()),
                            ":version", number(content.getVersion()),
                            ":schemaVersion", number(content.getSchemaVersion()),
                            ":sizeBytes", number(content.getSizeBytes()),
                            ":updatedAt", AttributeValue.fromS(content.getUpdatedAt())))
                    .returnValuesOnConditionCheckFailure(
                        ReturnValuesOnConditionCheckFailure.ALL_OLD))
        .build();
  }

  private static AttributeValue number(int value) {
    return AttributeValue.fromN(Integer.toString(value));
  }

  /** For a transaction that deletes the page too. */
  public TransactWriteItem deleteItem(String pageId) {
    return TransactWriteItem.builder()
        .delete(
            d -> d.tableName(table.tableName()).key(Map.of("pageId", AttributeValue.fromS(pageId))))
        .build();
  }
}
