package com.pdfdesk.service.content.repository;

import com.pdfdesk.service.content.model.PageContent;
import java.util.Map;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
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

  /** For a transaction that deletes the page too. */
  public TransactWriteItem deleteItem(String pageId) {
    return TransactWriteItem.builder()
        .delete(
            d -> d.tableName(table.tableName()).key(Map.of("pageId", AttributeValue.fromS(pageId))))
        .build();
  }
}
