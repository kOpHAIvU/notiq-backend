package com.pdfdesk.service.pages.repository;

import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.pages.model.Page;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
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
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

@Repository
public class PageRepository {
  private static final TableSchema<Page> SCHEMA = TableSchema.fromBean(Page.class);

  private static final int WRITE_CHUNK = 25;
  private static final int READ_CHUNK = 100;
  private static final int LIST_PAGE_SIZE = 50;
  private static final int SEARCH_PAGE_SIZE = 100;
  private static final int SEARCH_MAX_PAGES = 10;
  private static final int MAX_TRANSACTION_ATTEMPTS = 5;
  private static final String CONDITION_FAILED = "ConditionalCheckFailed";

  private static final String OWNED = "ownerId = :me";
  private static final String NOT_TRASHED = "attribute_not_exists(trashedAt)";
  private static final String OWNED_AND_ACTIVE = OWNED + " AND " + NOT_TRASHED;
  private static final Expression ACTIVE_ONLY =
      Expression.builder().expression(NOT_TRASHED).build();

  private final DynamoDbClient client;
  private final DynamoDbEnhancedClient enhancedClient;
  private final DynamoDbTable<Page> table;
  private final PageContentRepository contentRepository;

  public PageRepository(
      DynamoDbClient client,
      DynamoDbEnhancedClient enhancedClient,
      PageContentRepository contentRepository) {
    this.client = client;
    this.enhancedClient = enhancedClient;
    this.table = enhancedClient.table("pages", SCHEMA);
    this.contentRepository = contentRepository;
  }

  public Page findById(String id) {
    return table.getItem(r -> r.key(key(id)).consistentRead(true));
  }

  /** Missing ids are left out; order isn't kept. */
  public List<Page> findByIds(Collection<String> ids) {
    List<Page> found = new ArrayList<>();
    for (List<String> chunk : chunks(List.copyOf(ids), READ_CHUNK)) {
      ReadBatch.Builder<Page> batch = ReadBatch.builder(Page.class).mappedTableResource(table);
      chunk.forEach(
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

  /** Children in {@code position} order, without trashed ones. */
  public List<Page> findActiveChildren(String ownerId, String parentId) {
    return queryChildren(ownerId, parentId, ACTIVE_ONLY).toList();
  }

  /** Children in {@code position} order, trashed ones included. */
  public List<Page> findChildren(String ownerId, String parentId) {
    return queryChildren(ownerId, parentId, null).toList();
  }

  /**
   * Like {@link #findChildren} but re-read from the table, because the index can lag: a page that
   * was just moved away must not be trashed or deleted with its old parent. Order isn't kept.
   */
  public List<Page> findCurrentChildren(String ownerId, String parentId) {
    List<String> ids = findChildren(ownerId, parentId).stream().map(Page::getId).toList();
    String ownerParent = Page.ownerParentKey(ownerId, parentId);
    return findByIds(ids).stream()
        .filter(page -> ownerParent.equals(page.getOwnerParent()))
        .toList();
  }

  /** {@code exceptId} is the page that just left this parent; the index may still list it. */
  public boolean hasActiveChildren(String ownerId, String parentId, String exceptId) {
    return queryChildren(ownerId, parentId, ACTIVE_ONLY)
        .anyMatch(page -> !page.getId().equals(exceptId));
  }

  private Stream<Page> queryChildren(String ownerId, String parentId, Expression filter) {
    return table
        .index(Page.BY_PARENT)
        .query(
            r ->
                r.queryConditional(partition(Page.ownerParentKey(ownerId, parentId)))
                    .filterExpression(filter))
        .stream()
        .flatMap(result -> result.items().stream());
  }

  /** Oldest favorite first. */
  public List<Page> findFavorites(String ownerId) {
    return table
        .index(Page.BY_OWNER_FAVORITE)
        .query(r -> r.queryConditional(partition(ownerId)).filterExpression(ACTIVE_ONLY))
        .stream()
        .flatMap(result -> result.items().stream())
        .toList();
  }

  /** Last updated first. */
  public List<Page> findRecent(String ownerId, int limit) {
    return table
        .index(Page.BY_OWNER_UPDATED)
        .query(
            r ->
                r.queryConditional(partition(ownerId))
                    .filterExpression(ACTIVE_ONLY)
                    .scanIndexForward(false)
                    .limit(LIST_PAGE_SIZE))
        .stream()
        .flatMap(result -> result.items().stream())
        .limit(limit)
        .toList();
  }

  /** Last updated first. Reads at most 1000 items, so it can miss old pages of a huge workspace. */
  public List<Page> search(String ownerId, String normalizedQuery, int limit) {
    Expression filter =
        Expression.builder()
            .expression("contains(titleSearch, :q) AND " + NOT_TRASHED)
            .putExpressionValue(":q", AttributeValue.fromS(normalizedQuery))
            .build();
    return table
        .index(Page.BY_OWNER_UPDATED)
        .query(
            r ->
                r.queryConditional(partition(ownerId))
                    .filterExpression(filter)
                    .scanIndexForward(false)
                    .limit(SEARCH_PAGE_SIZE))
        .stream()
        .limit(SEARCH_MAX_PAGES)
        .flatMap(result -> result.items().stream())
        .limit(limit)
        .toList();
  }

  /** The pages the user trashed (not their descendants), last trashed first. */
  public List<Page> findTrashedRoots(String ownerId) {
    return table
        .index(Page.BY_OWNER_TRASHED)
        .query(
            r ->
                r.queryConditional(partition(ownerId))
                    .filterExpression(Expression.builder().expression("trashedRootId = id").build())
                    .scanIndexForward(false))
        .stream()
        .flatMap(result -> result.items().stream())
        .toList();
  }

  /** Every owner's expired trash. Scans the sparse index, which holds only trashed pages. */
  public List<Page> findRootsTrashedBefore(String cutoff) {
    Expression filter =
        Expression.builder()
            .expression("trashedAt < :cutoff AND trashedRootId = id")
            .putExpressionValue(":cutoff", AttributeValue.fromS(cutoff))
            .build();
    return table.index(Page.BY_OWNER_TRASHED).scan(r -> r.filterExpression(filter)).stream()
        .flatMap(result -> result.items().stream())
        .toList();
  }

  /**
   * Creates the page and its content, and marks the parent as having children, all or nothing.
   *
   * @return false when the id is taken, or the parent is missing, someone else's or trashed
   */
  public boolean create(Page page, PageContent content) {
    List<TransactWriteItem> items = new ArrayList<>();
    items.add(
        TransactWriteItem.builder()
            .put(
                p ->
                    p.tableName(table.tableName())
                        .item(SCHEMA.itemToMap(page, true))
                        .conditionExpression("attribute_not_exists(id)"))
            .build());
    items.add(contentRepository.putItem(content));
    if (!Page.ROOT.equals(page.getParentId())) {
      items.add(
          updateItem(
              page.getOwnerId(),
              page.getParentId(),
              new PageUpdate().set("hasChildren", true),
              OWNED_AND_ACTIVE));
    }
    return transact(items);
  }

  /**
   * Stores a new version of the page's document and touches the page, all or nothing.
   *
   * @param expectedVersion the stored version it replaces
   */
  public ContentSave saveContent(PageContent content, int expectedVersion) {
    PageUpdate touch = new PageUpdate().set("updatedAt", content.getUpdatedAt());
    List<CancellationReason> reasons =
        tryTransact(
            List.of(
                updateItem(content.getOwnerId(), content.getPageId(), touch, OWNED_AND_ACTIVE),
                contentRepository.replaceItem(content, expectedVersion)));
    if (reasons.isEmpty()) {
      return ContentSave.of(ContentSave.Status.SAVED);
    }
    // Same order as the items above.
    if (CONDITION_FAILED.equals(reasons.get(0).code())) {
      return ContentSave.of(ContentSave.Status.PAGE_REFUSED);
    }
    AttributeValue stored = reasons.get(1).item().get("version");
    return new ContentSave(
        ContentSave.Status.STALE_VERSION, stored == null ? null : Integer.valueOf(stored.n()));
  }

  /**
   * @return the page after the update, or empty when it is missing, someone else's or trashed
   */
  public Optional<Page> updateActive(String ownerId, String id, PageUpdate update) {
    return update(ownerId, id, update, OWNED_AND_ACTIVE);
  }

  /**
   * @return the page after the update, or empty when it is missing or someone else's
   */
  public Optional<Page> update(String ownerId, String id, PageUpdate update) {
    return update(ownerId, id, update, OWNED);
  }

  private Optional<Page> update(String ownerId, String id, PageUpdate update, String condition) {
    try {
      var response =
          client.updateItem(
              r ->
                  r.tableName(table.tableName())
                      .key(Map.of("id", AttributeValue.fromS(id)))
                      .updateExpression(update.expression())
                      .conditionExpression(condition)
                      .expressionAttributeNames(update.names())
                      .expressionAttributeValues(update.valuesWithOwner(ownerId))
                      .returnValues(ReturnValue.ALL_NEW));
      return Optional.of(SCHEMA.mapToItem(response.attributes()));
    } catch (ConditionalCheckFailedException ex) {
      return Optional.empty();
    }
  }

  /**
   * Applies one update per page id, 25 at a time. Pages deleted in the meantime are skipped.
   *
   * <p>These are transactions of updates rather than {@code BatchWriteItem}, which can only replace
   * whole items and would undo a rename made since the page was read.
   */
  public void updateAll(String ownerId, Map<String, PageUpdate> updates) {
    for (var chunk : chunks(List.copyOf(updates.entrySet()), WRITE_CHUNK)) {
      boolean applied =
          transact(
              chunk.stream()
                  .map(e -> updateItem(ownerId, e.getKey(), e.getValue(), OWNED))
                  .toList());
      if (!applied) {
        chunk.forEach(e -> update(ownerId, e.getKey(), e.getValue()));
      }
    }
  }

  /** Deletes the page and its content, unless the page moved or was restored since it was read. */
  public boolean delete(Page page) {
    Map<String, AttributeValue> values = new HashMap<>();
    values.put(":me", AttributeValue.fromS(page.getOwnerId()));
    values.put(":parent", AttributeValue.fromS(page.getParentId()));
    String trashState = NOT_TRASHED;
    if (page.getTrashedRootId() != null) {
      values.put(":root", AttributeValue.fromS(page.getTrashedRootId()));
      trashState = "trashedRootId = :root";
    }
    String condition = OWNED + " AND parentId = :parent AND " + trashState;
    return transact(
        List.of(
            TransactWriteItem.builder()
                .delete(
                    d ->
                        d.tableName(table.tableName())
                            .key(Map.of("id", AttributeValue.fromS(page.getId())))
                            .conditionExpression(condition)
                            .expressionAttributeValues(values))
                .build(),
            contentRepository.deleteItem(page.getId())));
  }

  private TransactWriteItem updateItem(
      String ownerId, String id, PageUpdate update, String condition) {
    return TransactWriteItem.builder()
        .update(
            u ->
                u.tableName(table.tableName())
                    .key(Map.of("id", AttributeValue.fromS(id)))
                    .updateExpression(update.expression())
                    .conditionExpression(condition)
                    .expressionAttributeNames(update.names())
                    .expressionAttributeValues(update.valuesWithOwner(ownerId)))
        .build();
  }

  /**
   * @return false when a condition failed
   */
  private boolean transact(List<TransactWriteItem> items) {
    return tryTransact(items).isEmpty();
  }

  /**
   * Retries when another transaction holds one of the items, e.g. two pages created under the same
   * parent at once; the SDK doesn't retry that itself.
   *
   * @return one reason per item when a condition failed, or empty when the items were written
   */
  private List<CancellationReason> tryTransact(List<TransactWriteItem> items) {
    for (int attempt = 1; ; attempt++) {
      try {
        client.transactWriteItems(r -> r.transactItems(items));
        return List.of();
      } catch (TransactionCanceledException ex) {
        if (hasReason(ex, CONDITION_FAILED)) {
          return ex.cancellationReasons();
        }
        if (!hasReason(ex, "TransactionConflict") || attempt == MAX_TRANSACTION_ATTEMPTS) {
          throw ex;
        }
        backOff(attempt, ex);
      }
    }
  }

  private static boolean hasReason(TransactionCanceledException ex, String code) {
    return ex.cancellationReasons().stream().anyMatch(reason -> code.equals(reason.code()));
  }

  private static void backOff(int attempt, TransactionCanceledException cause) {
    try {
      Thread.sleep(ThreadLocalRandom.current().nextLong(10, 50L << attempt));
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw cause;
    }
  }

  private static Key key(String id) {
    return Key.builder().partitionValue(id).build();
  }

  private static QueryConditional partition(String value) {
    return QueryConditional.keyEqualTo(key(value));
  }

  private static <T> List<List<T>> chunks(List<T> items, int size) {
    List<List<T>> chunks = new ArrayList<>();
    for (int from = 0; from < items.size(); from += size) {
      chunks.add(items.subList(from, Math.min(from + size, items.size())));
    }
    return chunks;
  }
}
