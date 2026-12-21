package com.pdfdesk.service.pages.service;

import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.SOMEONE_ELSE;
import static com.pdfdesk.service.pages.PageFixtures.page;
import static com.pdfdesk.service.pages.PageFixtures.trashed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.assets.dto.AssetUrl;
import com.pdfdesk.service.assets.service.AssetCleanupService;
import com.pdfdesk.service.assets.service.AssetUrlService;
import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.pages.dto.CreatePageInput;
import com.pdfdesk.service.pages.dto.PageIconInput;
import com.pdfdesk.service.pages.dto.UpdatePageInput;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.model.PageIconType;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.repository.PageUpdate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.graphql.data.ArgumentValue;
import software.amazon.awssdk.core.SdkBytes;

@ExtendWith(MockitoExtension.class)
class PageServiceTest {
  private static final String ID = "0193e0a0-0000-7000-8000-000000000001";

  @Mock private PageRepository repository;
  @Mock private PageContentRepository contentRepository;
  @Mock private AssetUrlService assetUrls;
  @Mock private AssetCleanupService assetCleanup;
  @Captor private ArgumentCaptor<Page> createdPage;
  @Captor private ArgumentCaptor<PageContent> createdContent;
  @Captor private ArgumentCaptor<PageUpdate> update;

  private PageService service;

  @BeforeEach
  void setUp() {
    PageGuard guard = new PageGuard(repository);
    service =
        new PageService(
            repository,
            contentRepository,
            new PageTreeService(repository, guard, assetCleanup),
            guard,
            assetUrls);
  }

  private Page stored(Page page) {
    lenient().when(repository.findById(page.getId())).thenReturn(page);
    lenient()
        .when(repository.updateActive(eq(ME), eq(page.getId()), any()))
        .thenReturn(Optional.of(page));
    return page;
  }

  private static void assertFails(int code, ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOf(PageException.class).extracting("code").isEqualTo(code);
  }

  private static CreatePageInput create(String id, String parentId) {
    return new CreatePageInput(id, parentId, "a0", "Tiêu đề");
  }

  private static UpdatePageInput title(String title) {
    return new UpdatePageInput(
        ArgumentValue.ofNullable(title),
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.omitted());
  }

  private static UpdatePageInput icon(PageIconInput icon) {
    return new UpdatePageInput(
        ArgumentValue.omitted(),
        ArgumentValue.ofNullable(icon),
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.omitted());
  }

  private static UpdatePageInput cover(String assetId) {
    return new UpdatePageInput(
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.ofNullable(assetId),
        ArgumentValue.omitted(),
        ArgumentValue.omitted());
  }

  private static UpdatePageInput favorite(boolean favorite) {
    return new UpdatePageInput(
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.omitted(),
        ArgumentValue.ofNullable(favorite),
        ArgumentValue.omitted());
  }

  @Test
  void createStoresThePageWithAnEmptyDocument() {
    stored(page("parent", Page.ROOT));
    when(repository.create(createdPage.capture(), createdContent.capture())).thenReturn(true);

    Page page = service.create(ME, create(ID, "parent"));

    assertThat(page).isSameAs(createdPage.getValue());
    assertThat(page.getOwnerParent()).isEqualTo("me#parent");
    assertThat(page.getTitleSearch()).isEqualTo("tieu de");
    assertThat(createdContent.getValue().getPageId()).isEqualTo(ID);
    assertThat(createdContent.getValue().getVersion()).isZero();
  }

  @Test
  void createAgainWithTheSameIdReturnsTheFirstPage() {
    Page first = stored(page(ID, Page.ROOT));

    assertThat(service.create(ME, create(ID, null))).isSameAs(first);
    verify(repository, never()).create(any(), any());
  }

  @Test
  void createThatLosesARaceReturnsTheWinner() {
    Page winner = page(ID, Page.ROOT);
    when(repository.findById(ID)).thenReturn(null, winner);
    when(repository.create(any(), any())).thenReturn(false);

    assertThat(service.create(ME, create(ID, null))).isSameAs(winner);
  }

  @Test
  void createNeedsAnActiveParentOfTheCaller() {
    stored(trashed(page("bin", Page.ROOT), "bin"));

    assertFails(202, () -> service.create(ME, create(ID, "bin")));
    assertFails(201, () -> service.create(ME, create(ID, "missing")));
    assertFails(201, () -> service.create(ME, create(ID, Page.ROOT)));
  }

  @Test
  void createRefusesAnIdThatIsNotAUuid() {
    assertThatThrownBy(() -> service.create(ME, create("nope", null)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void someoneElsesPageLooksMissing() {
    Page theirs = page(ID, Page.ROOT);
    theirs.setOwnerId(SOMEONE_ELSE);
    when(repository.findById(ID)).thenReturn(theirs);
    when(repository.updateActive(eq(ME), eq(ID), any())).thenReturn(Optional.empty());

    assertFails(201, () -> service.get(ME, ID));
    assertFails(201, () -> service.children(ME, ID));
    assertFails(201, () -> service.create(ME, create(ID, null)));
    assertFails(201, () -> service.update(ME, ID, title("x")));
    assertFails(201, () -> service.markOpened(ME, ID));
    assertFails(201, () -> service.duplicate(ME, ID));
  }

  @Test
  void aTrashedPageCanBeReadButNotChanged() {
    Page page = stored(trashed(page("p", Page.ROOT), "p"));
    when(repository.updateActive(eq(ME), eq("p"), any())).thenReturn(Optional.empty());

    assertThat(service.get(ME, "p")).isSameAs(page);
    assertFails(202, () -> service.update(ME, "p", title("x")));
    assertFails(202, () -> service.markOpened(ME, "p"));
    assertFails(202, () -> service.duplicate(ME, "p"));
  }

  @Test
  void updateChangesOnlyTheGivenFields() {
    stored(page("p", Page.ROOT));

    service.update(ME, "p", title(" Đường "));

    verify(repository).updateActive(eq(ME), eq("p"), update.capture());
    assertThat(update.getValue().toString())
        .contains("title=AttributeValue(S=Đường)", "titleSearch=AttributeValue(S=duong)")
        .contains("updatedAt")
        .doesNotContain("icon", "coverAssetId", "isFavorite", "fullWidth");
  }

  @Test
  void updateWithNothingToChangeWritesNothing() {
    Page page = stored(page("p", Page.ROOT));

    assertThat(service.update(ME, "p", favorite(false))).isSameAs(page);
    verify(repository, never()).updateActive(any(), any(), any());
  }

  @Test
  void favoriteSetsAndRemovesFavoritedAt() {
    Page page = stored(page("p", Page.ROOT));
    service.update(ME, "p", favorite(true));
    page.setIsFavorite(true);
    service.update(ME, "p", favorite(false));

    verify(repository, times(2)).updateActive(eq(ME), eq("p"), update.capture());
    assertThat(update.getAllValues().get(0).toString()).contains("favoritedAt=AttributeValue(S=");
    assertThat(update.getAllValues().get(1).toString()).contains("favoritedAt=null");
  }

  @Test
  void nullClearsTheIcon() {
    stored(page("p", Page.ROOT));

    service.update(ME, "p", icon(null));

    verify(repository).updateActive(eq(ME), eq("p"), update.capture());
    assertThat(update.getValue().toString()).contains("icon=null");
  }

  @Test
  void coverAndIconTakeAReadyAsset() {
    stored(page("p", Page.ROOT));
    when(assetUrls.requireReady(ME, "asset-1")).thenReturn("asset-1");

    service.update(ME, "p", cover("asset-1"));
    service.update(ME, "p", icon(new PageIconInput(PageIconType.ASSET, "asset-1")));

    verify(repository, times(2)).updateActive(eq(ME), eq("p"), update.capture());
    assertThat(update.getAllValues().get(0).toString())
        .contains("coverAssetId=AttributeValue(S=asset-1)");
    assertThat(update.getAllValues().get(1).toString()).contains("icon=", "asset-1");
  }

  @Test
  void coverAndIconRefuseOtherAssets() {
    stored(page("p", Page.ROOT));
    when(assetUrls.requireReady(ME, "nope")).thenThrow(new IllegalArgumentException("Unknown"));

    assertThatThrownBy(() -> service.update(ME, "p", cover("nope")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> service.update(ME, "p", icon(new PageIconInput(PageIconType.ASSET, "nope"))))
        .isInstanceOf(IllegalArgumentException.class);
    verify(repository, never()).updateActive(any(), any(), any());
  }

  @Test
  void coverUrlsFollowThePagesInOneLookup() {
    Page gone = page("gone", Page.ROOT);
    gone.setCoverAssetId("deleted");
    Page covered = page("covered", Page.ROOT);
    covered.setCoverAssetId("asset-1");
    when(assetUrls.sign(ME, List.of("deleted", "asset-1")))
        .thenReturn(List.of(new AssetUrl("asset-1", "https://signed", "later")));

    assertThat(service.coverUrls(List.of(gone, page("plain", Page.ROOT), covered)))
        .isEqualTo(Map.of(covered, "https://signed"));
  }

  @Test
  void duplicateCopiesTheContentRightAfterTheOriginal() {
    stored(page("p", Page.ROOT));
    Page next = page("next", Page.ROOT);
    next.setPosition("a1");
    when(repository.findChildren(ME, Page.ROOT)).thenReturn(List.of(page("p", Page.ROOT), next));
    PageContent content = PageContent.empty("p", ME, "2026-12-01T00:00:00Z");
    content.setVersion(7);
    content.setBlocks(SdkBytes.fromUtf8String("document"));
    when(contentRepository.findByPageId("p")).thenReturn(content);
    when(repository.create(any(), createdContent.capture())).thenReturn(true);

    Page copy = service.duplicate(ME, "p");

    assertThat(copy.getTitle()).isEqualTo("Title p (copy)");
    assertThat(copy.getPosition()).isEqualTo("a0V");
    assertThat(copy.getHasChildren()).isFalse();
    assertThat(createdContent.getValue().getPageId()).isEqualTo(copy.getId());
    assertThat(createdContent.getValue().getVersion()).isZero();
    assertThat(createdContent.getValue().getBlocks().asUtf8String()).isEqualTo("document");
  }

  @Test
  void duplicateProtectsTheSharedImagesBeforeTheCopyExists() {
    stored(page("p", Page.ROOT));
    when(repository.create(any(), any())).thenReturn(true);

    service.duplicate(ME, "p");

    InOrder order = inOrder(repository);
    order.verify(repository).updateActive(eq(ME), eq("p"), update.capture());
    order.verify(repository).create(any(), any());
    assertThat(update.getValue().toString()).contains("assetsSharedAt=AttributeValue(S=");
  }

  @Test
  void duplicateRenumbersSiblingsWhenThereIsNoRoom() {
    Page original = stored(page("p", Page.ROOT));
    original.setPosition("5");
    Page next = page("next", Page.ROOT);
    next.setPosition("6");
    when(repository.findChildren(ME, Page.ROOT)).thenReturn(List.of(original, next));
    when(repository.create(any(), any())).thenReturn(true);

    assertThat(service.duplicate(ME, "p").getPosition()).isEqualTo("a0V");
    verify(repository).updateAll(eq(ME), any());
  }

  @Test
  void searchIgnoresCaseAndAccentsAndCapsTheLimit() {
    service.search(ME, " Tiêu ĐỀ ", 1000);

    verify(repository).search(ME, "tieu de", 50);
  }

  @Test
  void blankSearchFindsNothing() {
    assertThat(service.search(ME, "  ", 20)).isEmpty();
    verifyNoInteractions(repository);
  }
}
