package com.pdfdesk.service.pages.service;

import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.SOMEONE_ELSE;
import static com.pdfdesk.service.pages.PageFixtures.page;
import static com.pdfdesk.service.pages.PageFixtures.trashed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.assets.service.AssetCleanupService;
import com.pdfdesk.service.pages.dto.PageRef;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.repository.PageUpdate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PageTreeServiceTest {
  private static final PageUpdate HAS_CHILDREN = new PageUpdate().set("hasChildren", true);
  private static final PageUpdate NO_CHILDREN = new PageUpdate().set("hasChildren", false);
  private static final PageUpdate UNTRASH =
      new PageUpdate().set("trashedAt", null).set("trashedRootId", null);

  @Mock private PageRepository repository;
  @Mock private AssetCleanupService assetCleanup;
  @Captor private ArgumentCaptor<Map<String, PageUpdate>> updates;

  private PageTreeService service;

  @BeforeEach
  void setUp() {
    service = new PageTreeService(repository, new PageGuard(repository), assetCleanup);
  }

  private Page stored(Page page) {
    lenient().when(repository.findById(page.getId())).thenReturn(page);
    lenient()
        .when(repository.updateActive(eq(ME), eq(page.getId()), any()))
        .thenReturn(Optional.of(page));
    lenient()
        .when(repository.update(eq(ME), eq(page.getId()), any()))
        .thenReturn(Optional.of(page));
    return page;
  }

  private static void assertFails(int code, ThrowingCallable call) {
    assertThatThrownBy(call).isInstanceOf(PageException.class).extracting("code").isEqualTo(code);
  }

  @Test
  void moveWritesThePageOnceAndUpdatesBothParents() {
    stored(page("old", Page.ROOT));
    stored(page("new", Page.ROOT));
    stored(page("p", "old"));
    when(repository.hasActiveChildren(ME, "old", "p")).thenReturn(false);

    service.move(ME, "p", "new", "a5");

    verify(repository)
        .updateActive(ME, "p", new PageUpdate().parent(ME, "new").set("position", "a5"));
    verify(repository).update(ME, "old", NO_CHILDREN);
    verify(repository).update(ME, "new", HAS_CHILDREN);
    verify(repository, never()).updateAll(any(), any());
  }

  @Test
  void moveAmongSiblingsLeavesTheParentAlone() {
    stored(page("parent", Page.ROOT));
    stored(page("p", "parent"));

    service.move(ME, "p", "parent", "a5");

    verify(repository, never()).update(any(), any(), any());
  }

  @Test
  void moveIntoItselfOrADescendantIsRefused() {
    stored(page("p", Page.ROOT));
    stored(page("child", "p"));
    stored(page("grandchild", "child"));

    assertFails(203, () -> service.move(ME, "p", "p", "a0"));
    assertFails(203, () -> service.move(ME, "p", "grandchild", "a0"));
    verify(repository, never()).updateActive(any(), any(), any());
  }

  @Test
  void moveIntoATrashedPageIsRefused() {
    stored(page("p", Page.ROOT));
    stored(trashed(page("bin", Page.ROOT), "bin"));

    assertFails(202, () -> service.move(ME, "p", "bin", "a0"));
  }

  @Test
  void moveWithALongPositionRenumbersTheSiblingsInOrder() {
    Page moved = page("p", Page.ROOT);
    moved.setPosition("a0" + "V".repeat(50));
    stored(moved);
    Page before = page("before", Page.ROOT);
    Page after = page("after", Page.ROOT);
    after.setPosition("a1");
    when(repository.findChildren(ME, Page.ROOT)).thenReturn(List.of(before, after));

    Page result = service.move(ME, "p", null, moved.getPosition());

    verify(repository).updateAll(eq(ME), updates.capture());
    assertThat(updates.getValue())
        .containsEntry("before", new PageUpdate().set("position", "a0"))
        .containsEntry("p", new PageUpdate().set("position", "a1"))
        .containsEntry("after", new PageUpdate().set("position", "a2"));
    assertThat(result.getPosition()).isEqualTo("a1");
  }

  @Test
  void trashMarksTheSubtreeButNotPagesTrashedEarlier() {
    stored(page("parent", Page.ROOT));
    stored(page("p", "parent"));
    when(repository.findCurrentChildren(ME, "p"))
        .thenReturn(List.of(page("child", "p"), trashed(page("earlier", "p"), "earlier")));
    when(repository.findCurrentChildren(ME, "child"))
        .thenReturn(List.of(page("grandchild", "child")));
    when(repository.findCurrentChildren(ME, "grandchild")).thenReturn(List.of());

    service.trash(ME, "p");

    verify(repository, times(2)).updateAll(eq(ME), updates.capture());
    assertThat(updates.getAllValues())
        .extracting(Map::keySet)
        .containsExactly(Set.of("child"), Set.of("grandchild"));
    assertThat(updates.getAllValues().get(0).get("child").toString())
        .contains("trashedAt", "trashedRootId=AttributeValue(S=p)");
    verify(repository, never()).findCurrentChildren(ME, "earlier");
    verify(repository).update(ME, "parent", NO_CHILDREN);
  }

  @Test
  void trashKeepsHasChildrenWhenASiblingIsLeft() {
    stored(page("p", "parent"));
    when(repository.findCurrentChildren(ME, "p")).thenReturn(List.of());
    when(repository.hasActiveChildren(ME, "parent", "p")).thenReturn(true);

    service.trash(ME, "p");

    verify(repository, never()).update(any(), any(), any());
  }

  @Test
  void restoreBringsBackTheSubtreeUnderItsParentRootLast() {
    stored(page("parent", Page.ROOT));
    stored(trashed(page("p", "parent"), "p"));
    when(repository.findCurrentChildren(ME, "p"))
        .thenReturn(
            List.of(trashed(page("child", "p"), "p"), trashed(page("earlier", "p"), "earlier")));
    when(repository.findCurrentChildren(ME, "child")).thenReturn(List.of());

    service.restore(ME, "p");

    InOrder order = inOrder(repository);
    order.verify(repository).updateAll(ME, Map.of("child", UNTRASH));
    order.verify(repository).update(ME, "p", UNTRASH);
    order.verify(repository).update(ME, "parent", HAS_CHILDREN);
  }

  @Test
  void restoreGoesToTheTopLevelWhenTheParentIsGoneOrTrashed() {
    stored(trashed(page("bin", Page.ROOT), "bin"));
    stored(trashed(page("a", "deleted"), "a"));
    stored(trashed(page("b", "bin"), "b"));
    when(repository.findCurrentChildren(eq(ME), anyString())).thenReturn(List.of());
    PageUpdate toTopLevel =
        new PageUpdate().set("trashedAt", null).set("trashedRootId", null).parent(ME, Page.ROOT);

    service.restore(ME, "a");
    service.restore(ME, "b");

    verify(repository).update(ME, "a", toTopLevel);
    verify(repository).update(ME, "b", toTopLevel);
    verify(repository, never()).update(ME, "bin", HAS_CHILDREN);
  }

  @Test
  void deleteForeverRemovesTheDeepestPagesFirstAndImagesBeforeTheirPage() {
    Page root = stored(trashed(page("p", Page.ROOT), "p"));
    Page child = stored(trashed(page("child", "p"), "p"));
    Page grandchild = stored(trashed(page("grandchild", "child"), "p"));
    grandchild.setAssetsSharedAt("2026-12-01T00:00:00Z");
    when(repository.findCurrentChildren(ME, "p"))
        .thenReturn(List.of(child, trashed(page("earlier", "p"), "earlier")));
    when(repository.findCurrentChildren(ME, "child")).thenReturn(List.of(grandchild));
    when(repository.findCurrentChildren(ME, "grandchild")).thenReturn(List.of());
    when(repository.delete(any())).thenReturn(true);

    assertThat(service.deleteForever(ME, "p")).isEqualTo(3);

    InOrder order = inOrder(repository, assetCleanup);
    order.verify(assetCleanup).deleteForPage("grandchild", "2026-12-01T00:00:00Z");
    order.verify(repository).delete(grandchild);
    order.verify(assetCleanup).deleteForPage("child", null);
    order.verify(repository).delete(child);
    order.verify(assetCleanup).deleteForPage("p", null);
    order.verify(repository).delete(root);
  }

  @Test
  void deleteForeverKeepsImagesOfAPageRestoredMeanwhile() {
    stored(trashed(page("p", Page.ROOT), "p"));
    stored(page("child", "p"));
    when(repository.findCurrentChildren(ME, "p"))
        .thenReturn(List.of(trashed(page("child", "p"), "p")));
    when(repository.findCurrentChildren(ME, "child")).thenReturn(List.of());

    service.deleteForever(ME, "p");

    verify(assetCleanup, never()).deleteForPage(eq("child"), any());
  }

  @Test
  void aPageStaysUntilItsImagesAreGone() {
    stored(trashed(page("p", Page.ROOT), "p"));
    when(repository.findCurrentChildren(ME, "p")).thenReturn(List.of());
    doThrow(new IllegalStateException("S3 is down")).when(assetCleanup).deleteForPage("p", null);

    assertThatThrownBy(() -> service.deleteForever(ME, "p")).hasMessage("S3 is down");
    verify(repository, never()).delete(any());
  }

  @Test
  void restoreAndDeleteNeedATrashedRoot() {
    stored(page("active", Page.ROOT));
    stored(trashed(page("descendant", "p"), "p"));

    for (String id : List.of("active", "descendant")) {
      assertFails(205, () -> service.restore(ME, id));
      assertFails(205, () -> service.deleteForever(ME, id));
    }
    verify(repository, never()).delete(any());
  }

  @Test
  void someoneElsesPageLooksMissing() {
    stored(page("mine", Page.ROOT));
    Page theirs = page("theirs", Page.ROOT);
    theirs.setOwnerId(SOMEONE_ELSE);
    when(repository.findById("theirs")).thenReturn(theirs);
    lenient()
        .when(repository.updateActive(any(), eq("theirs"), any()))
        .thenReturn(Optional.empty());

    assertFails(201, () -> service.move(ME, "theirs", null, "a0"));
    assertFails(201, () -> service.move(ME, "mine", "theirs", "a0"));
    assertFails(201, () -> service.trash(ME, "theirs"));
    assertFails(201, () -> service.restore(ME, "theirs"));
    assertFails(201, () -> service.deleteForever(ME, "theirs"));
  }

  @Test
  void purgeGoesOnAfterAPageThatWasRestoredOrFails() {
    Instant cutoff = Instant.parse("2026-12-01T00:00:00Z");
    Page restored = page("restored", Page.ROOT);
    Page broken = trashed(page("broken", Page.ROOT), "broken");
    Page expired = trashed(page("expired", Page.ROOT), "expired");
    List.of(restored, broken, expired).forEach(this::stored);
    when(repository.findRootsTrashedBefore("2026-12-01T00:00:00Z"))
        .thenReturn(List.of(restored, broken, expired));
    when(repository.findCurrentChildren(eq(ME), anyString())).thenReturn(List.of());
    when(repository.delete(broken)).thenThrow(new IllegalStateException("boom"));

    service.purgeTrashedBefore(cutoff);

    verify(repository, never()).delete(restored);
    verify(repository).delete(expired);
  }

  @Test
  void ancestorsAreRootFirstWithOneReadPerLevel() {
    Page top = page("top", Page.ROOT);
    Page middle = page("middle", "top");
    when(repository.findByIds(Set.of("middle", "top"))).thenReturn(List.of(middle, top));

    List<List<PageRef>> result =
        service.ancestors(List.of(page("a", "middle"), page("b", "top"), page("c", Page.ROOT)));

    PageRef topRef = new PageRef("top", "Title top");
    assertThat(result)
        .containsExactly(
            List.of(topRef, new PageRef("middle", "Title middle")), List.of(topRef), List.of());
    verify(repository, times(1)).findByIds(any());
  }
}
