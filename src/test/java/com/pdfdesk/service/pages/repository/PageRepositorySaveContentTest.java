package com.pdfdesk.service.pages.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.OngoingStubbing;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;

@ExtendWith(MockitoExtension.class)
class PageRepositorySaveContentTest {
  private static final String NOW = "2026-12-20T10:00:00Z";
  private static final TransactWriteItemsResponse WRITTEN =
      TransactWriteItemsResponse.builder().build();
  private static final CancellationReason NONE = reason("None");
  private static final CancellationReason REFUSED = reason("ConditionalCheckFailed");
  private static final CancellationReason BUSY = reason("TransactionConflict");
  private static final CancellationReason STALE =
      REFUSED.toBuilder().item(Map.of("version", AttributeValue.fromN("9"))).build();

  @Mock private DynamoDbClient client;
  @Captor private ArgumentCaptor<Consumer<TransactWriteItemsRequest.Builder>> request;

  private final PageContent content = PageContent.of("p1", "me", 4, new byte[] {1}, 2, NOW);
  private PageRepository repository;

  @BeforeEach
  void setUp() {
    DynamoDbEnhancedClient enhanced =
        DynamoDbEnhancedClient.builder().dynamoDbClient(client).build();
    repository = new PageRepository(client, enhanced, new PageContentRepository(enhanced));
  }

  private static CancellationReason reason(String code) {
    return CancellationReason.builder().code(code).build();
  }

  private static TransactionCanceledException cancelled(CancellationReason... reasons) {
    return TransactionCanceledException.builder().cancellationReasons(reasons).build();
  }

  @SuppressWarnings("unchecked")
  private OngoingStubbing<TransactWriteItemsResponse> transaction() {
    return when(client.transactWriteItems(any(Consumer.class)));
  }

  @Test
  void bothItemsAreWrittenInOneConditionalTransaction() {
    transaction().thenReturn(WRITTEN);

    assertThat(repository.saveContent(content, 3).status()).isEqualTo(ContentSave.Status.SAVED);

    verify(client).transactWriteItems(request.capture());
    TransactWriteItemsRequest.Builder sent = TransactWriteItemsRequest.builder();
    request.getValue().accept(sent);
    List<Update> updates =
        sent.build().transactItems().stream().map(TransactWriteItem::update).toList();
    assertThat(updates).extracting(Update::tableName).containsExactly("pages", "page_contents");
    assertThat(updates)
        .extracting(Update::conditionExpression)
        .containsExactly(
            "ownerId = :me AND attribute_not_exists(trashedAt)",
            "ownerId = :me AND version = :expected");
    assertThat(updates.get(1).expressionAttributeValues())
        .containsEntry(":expected", AttributeValue.fromN("3"))
        .containsEntry(":version", AttributeValue.fromN("4"));
    assertThat(updates)
        .extracting(Update::expressionAttributeValues)
        .allSatisfy(
            values ->
                assertThat(values)
                    .containsEntry(":me", AttributeValue.fromS("me"))
                    .containsEntry(":updatedAt", AttributeValue.fromS(NOW)));
  }

  @Test
  void aFailedVersionConditionGivesTheStoredVersion() {
    transaction().thenThrow(cancelled(NONE, STALE));

    assertThat(repository.saveContent(content, 3))
        .isEqualTo(new ContentSave(ContentSave.Status.STALE_VERSION, 9));
  }

  @Test
  void aMissingContentItemHasNoVersion() {
    transaction().thenThrow(cancelled(NONE, REFUSED));

    assertThat(repository.saveContent(content, 3))
        .isEqualTo(new ContentSave(ContentSave.Status.STALE_VERSION, null));
  }

  @Test
  void thePageIsReportedWhenBothConditionsFail() {
    transaction().thenThrow(cancelled(REFUSED, STALE));

    assertThat(repository.saveContent(content, 3).status())
        .isEqualTo(ContentSave.Status.PAGE_REFUSED);
  }

  @Test
  void aTransactionConflictIsRetried() {
    transaction()
        .thenThrow(cancelled(NONE, BUSY))
        .thenThrow(cancelled(BUSY, NONE))
        .thenReturn(WRITTEN);

    assertThat(repository.saveContent(content, 3).status()).isEqualTo(ContentSave.Status.SAVED);
  }

  @Test
  void aLastingTransactionConflictIsNotReportedAsAStaleVersion() {
    transaction().thenThrow(cancelled(NONE, BUSY));

    assertThatThrownBy(() -> repository.saveContent(content, 3))
        .isInstanceOf(TransactionCanceledException.class);
    verify(client, times(5)).transactWriteItems(request.capture());
  }
}
