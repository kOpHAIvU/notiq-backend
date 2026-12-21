package com.pdfdesk.service.assets.repository;

import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.model.AssetStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.GetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.enhanced.dynamodb.model.UpdateItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

@Repository
public class AssetRepository {
  private static final int READ_CHUNK = 100;

  private static final Expression STILL_PENDING =
      Expression.builder()
          .expression("#current = :pending")
          .expressionNames(Map.of("#current", "status"))
          .expressionValues(Map.of(":pending", AttributeValue.fromS(AssetStatus.PENDING.name())))
          .build();

  private final DynamoDbEnhancedClient enhancedClient;
  private final DynamoDbTable<Asset> table;

  public AssetRepository(DynamoDbEnhancedClient enhancedClient) {
    this.enhancedClient = enhancedClient;
    this.table = enhancedClient.table("assets", TableSchema.fromBean(Asset.class));
  }

  public void create(Asset asset) {
    table.putItem(asset);
  }

  public Asset findById(String id) {
    return table.getItem(r -> r.key(key(id)).consistentRead(true));
  }

  /** Missing ids are left out; order isn't kept. {@code ids} must not repeat. */
  public List<Asset> findByIds(Collection<String> ids) {
    List<String> all = List.copyOf(ids);
    List<Asset> found = new ArrayList<>();
    for (int from = 0; from < all.size(); from += READ_CHUNK) {
      ReadBatch.Builder<Asset> batch = ReadBatch.builder(Asset.class).mappedTableResource(table);
      all.subList(from, Math.min(from + READ_CHUNK, all.size()))
          .forEach(
              id ->
                  batch.addGetItem(
                      GetItemEnhancedRequest.builder().key(key(id)).consistentRead(true).build()));
      enhancedClient
          .batchGetItem(r -> r.addReadBatch(batch.build()))
          .resultsForTable(table)
          .forEach(found::add);
    }
    return found;
  }

  public List<Asset> findByPage(String pageId) {
    return query(Asset.BY_PAGE, QueryConditional.keyEqualTo(key(pageId))).toList();
  }

  public List<Asset> findPendingBefore(String cutoff) {
    Key before = Key.builder().partitionValue(AssetStatus.PENDING.name()).sortValue(cutoff).build();
    return query(Asset.BY_STATUS_CREATED, QueryConditional.sortLessThan(before)).toList();
  }

  private Stream<Asset> query(String index, QueryConditional condition) {
    return table.index(index).query(r -> r.queryConditional(condition)).stream()
        .flatMap(result -> result.items().stream());
  }

  /**
   * Stores an asset that has just been made ready.
   *
   * @return false when it was deleted, or completed by another request, in the meantime
   */
  public boolean completePending(Asset asset) {
    try {
      table.updateItem(
          UpdateItemEnhancedRequest.builder(Asset.class)
              .item(asset)
              .conditionExpression(STILL_PENDING)
              .build());
      return true;
    } catch (ConditionalCheckFailedException ex) {
      return false;
    }
  }

  /**
   * @return false when it was completed or deleted in the meantime
   */
  public boolean deletePending(String id) {
    try {
      table.deleteItem(r -> r.key(key(id)).conditionExpression(STILL_PENDING));
      return true;
    } catch (ConditionalCheckFailedException ex) {
      return false;
    }
  }

  public void delete(String id) {
    table.deleteItem(key(id));
  }

  private static Key key(String id) {
    return Key.builder().partitionValue(id).build();
  }
}
