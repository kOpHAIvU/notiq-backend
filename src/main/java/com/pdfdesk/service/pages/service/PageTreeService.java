package com.pdfdesk.service.pages.service;

import com.pdfdesk.service.assets.service.AssetCleanupService;
import com.pdfdesk.service.pages.dto.PageRef;
import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.repository.PageUpdate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** Everything that changes or walks the shape of the tree: move, trash, restore, delete. */
@Service
@RequiredArgsConstructor
@Slf4j
public class PageTreeService {
  static final int MAX_ANCESTORS = 50;

  private final PageRepository pageRepository;
  private final PageGuard pageGuard;
  private final AssetCleanupService assetCleanupService;

  public Page move(String ownerId, String id, String newParentId, String position) {
    PagePositions.validate(position);
    Page page = pageGuard.requireActive(ownerId, id);
    String target = newParentId == null ? Page.ROOT : newParentId;
    Page parent = null;
    if (newParentId != null) {
      parent = pageGuard.requireActive(ownerId, newParentId);
      requireOutside(id, parent);
    }

    String oldParentId = page.getParentId();
    Page moved =
        pageGuard.updateActive(
            ownerId, id, new PageUpdate().parent(ownerId, target).set("position", position));

    if (!oldParentId.equals(target)) {
      refreshHasChildren(ownerId, oldParentId, id);
      if (parent != null && !Boolean.TRUE.equals(parent.getHasChildren())) {
        setHasChildren(ownerId, target, true);
      }
    }
    if (position.length() > PagePositions.REBALANCE_LENGTH) {
      rebalanceAround(moved);
    }
    return moved;
  }

  /** Refuses a target inside the moved page, and one too deep to be sure that it isn't. */
  private void requireOutside(String movedId, Page target) {
    Page current = target;
    for (int level = 0; level <= MAX_ANCESTORS && current != null; level++) {
      if (current.getId().equals(movedId)) {
        throw new PageException(PageErrorCode.INVALID_MOVE);
      }
      if (Page.ROOT.equals(current.getParentId())) {
        return;
      }
      current = pageRepository.findById(current.getParentId());
    }
    throw new PageException(PageErrorCode.INVALID_MOVE);
  }

  private void rebalanceAround(Page moved) {
    List<Page> siblings =
        new ArrayList<>(pageRepository.findChildren(moved.getOwnerId(), moved.getParentId()));
    // The index may not have caught up with the move yet.
    siblings.removeIf(sibling -> sibling.getId().equals(moved.getId()));
    siblings.add(moved);
    siblings.sort(Comparator.comparing(Page::getPosition));
    rebalance(moved.getOwnerId(), siblings);
  }

  /** Gives the pages fresh short positions in the given order, in the table and on the objects. */
  void rebalance(String ownerId, List<Page> ordered) {
    List<String> positions = PagePositions.sequence(ordered.size());
    Map<String, PageUpdate> updates = new LinkedHashMap<>();
    for (int i = 0; i < ordered.size(); i++) {
      Page page = ordered.get(i);
      page.setPosition(positions.get(i));
      updates.put(page.getId(), new PageUpdate().set("position", positions.get(i)));
    }
    pageRepository.updateAll(ownerId, updates);
  }

  /**
   * Trashes the page, then its descendants level by level. Each level is marked before its children
   * are listed, so a page created meanwhile is either found or refused by its trashed parent.
   */
  public Page trash(String ownerId, String id) {
    String now = Instant.now().toString();
    Page trashed = pageGuard.updateActive(ownerId, id, trashUpdate(now, id));

    Set<String> seen = new HashSet<>(Set.of(id));
    List<Page> level = List.of(trashed);
    while (!level.isEmpty()) {
      // A child that is already in Trash is a trashed root of its own: leave it and its subtree.
      level = nextLevel(level, seen, child -> child.getTrashedAt() == null);
      updateAll(ownerId, level, trashUpdate(now, id));
    }
    refreshHasChildren(ownerId, trashed.getParentId(), id);
    return trashed;
  }

  private static PageUpdate trashUpdate(String trashedAt, String rootId) {
    return new PageUpdate().set("trashedAt", trashedAt).set("trashedRootId", rootId);
  }

  /** Restores descendants first: if it stops halfway, the root is still in Trash to try again. */
  public Page restore(String ownerId, String id) {
    Page root = pageGuard.requireTrashedRoot(ownerId, id);
    updateAll(ownerId, trashedDescendants(root), trashUpdate(null, null));

    PageUpdate update = trashUpdate(null, null);
    boolean underParent = !Page.ROOT.equals(root.getParentId()) && hasActiveParent(root);
    if (!underParent) {
      update.parent(ownerId, Page.ROOT);
    }
    Page restored =
        pageRepository
            .update(ownerId, id, update)
            .orElseThrow(() -> new PageException(PageErrorCode.PAGE_NOT_FOUND));
    if (underParent) {
      setHasChildren(ownerId, restored.getParentId(), true);
    }
    return restored;
  }

  private boolean hasActiveParent(Page page) {
    Page parent = pageRepository.findById(page.getParentId());
    return parent != null
        && page.getOwnerId().equals(parent.getOwnerId())
        && parent.getTrashedAt() == null;
  }

  /**
   * Deletes the deepest pages first, and each page's images before the page: if it stops halfway,
   * the rest can still be found.
   *
   * @return how many pages were deleted
   */
  public int deleteForever(String ownerId, String id) {
    Page root = pageGuard.requireTrashedRoot(ownerId, id);
    List<Page> pages = new ArrayList<>(trashedDescendants(root));
    Collections.reverse(pages);
    pages.add(root);
    int deleted = 0;
    for (Page page : pages) {
      if (!isUnchanged(page)) {
        continue;
      }
      assetCleanupService.deleteForPage(page.getId(), page.getAssetsSharedAt());
      if (pageRepository.delete(page)) {
        deleted++;
      }
    }
    return deleted;
  }

  /**
   * Images can't be brought back, so make sure the page wasn't restored or moved since the read.
   */
  private boolean isUnchanged(Page page) {
    Page current = pageRepository.findById(page.getId());
    return current != null
        && current.getParentId().equals(page.getParentId())
        && Objects.equals(current.getTrashedRootId(), page.getTrashedRootId());
  }

  /** Deletes everything trashed before {@code cutoff}; one failure doesn't stop the others. */
  public void purgeTrashedBefore(Instant cutoff) {
    int roots = 0;
    int pages = 0;
    int failed = 0;
    for (Page root : pageRepository.findRootsTrashedBefore(cutoff.toString())) {
      try {
        pages += deleteForever(root.getOwnerId(), root.getId());
        roots++;
      } catch (PageException ex) {
        // Restored or already deleted since the scan.
        log.debug("Skipped purging page {}: {}", root.getId(), ex.getCode());
      } catch (RuntimeException ex) {
        failed++;
        log.error("Failed to purge page {}", root.getId(), ex);
      }
    }
    log.info("Trash purge: {} trashed pages, {} pages deleted, {} failed", roots, pages, failed);
  }

  /**
   * Parents before children. Skips children trashed on their own before the root was; includes ones
   * not marked at all, left behind by a trash or restore that stopped halfway.
   */
  private List<Page> trashedDescendants(Page root) {
    Set<String> seen = new HashSet<>(Set.of(root.getId()));
    List<Page> found = new ArrayList<>();
    List<Page> level = List.of(root);
    while (!level.isEmpty()) {
      level =
          nextLevel(
              level,
              seen,
              child ->
                  child.getTrashedRootId() == null
                      || child.getTrashedRootId().equals(root.getId()));
      found.addAll(level);
    }
    return found;
  }

  private List<Page> nextLevel(List<Page> level, Set<String> seen, Predicate<Page> include) {
    return level.stream()
        .flatMap(
            parent ->
                pageRepository.findCurrentChildren(parent.getOwnerId(), parent.getId()).stream())
        .filter(include)
        .filter(child -> seen.add(child.getId()))
        .toList();
  }

  private void updateAll(String ownerId, List<Page> pages, PageUpdate update) {
    if (!pages.isEmpty()) {
      pageRepository.updateAll(
          ownerId, pages.stream().collect(Collectors.toMap(Page::getId, page -> update)));
    }
  }

  private void refreshHasChildren(String ownerId, String parentId, String removedChildId) {
    if (!Page.ROOT.equals(parentId)
        && !pageRepository.hasActiveChildren(ownerId, parentId, removedChildId)) {
      setHasChildren(ownerId, parentId, false);
    }
  }

  private void setHasChildren(String ownerId, String parentId, boolean hasChildren) {
    pageRepository.update(ownerId, parentId, new PageUpdate().set("hasChildren", hasChildren));
  }

  /** Root first, in the order of {@code pages}. One batch read per level for all pages together. */
  public List<List<PageRef>> ancestors(List<Page> pages) {
    Map<String, Page> loaded = new HashMap<>();
    List<List<PageRef>> result = new ArrayList<>();
    List<Page> cursors = new ArrayList<>(pages);
    pages.forEach(page -> result.add(new LinkedList<>()));

    for (int level = 0; level < MAX_ANCESTORS; level++) {
      Set<String> missing =
          cursors.stream()
              .filter(Objects::nonNull)
              .map(Page::getParentId)
              .filter(id -> !Page.ROOT.equals(id) && !loaded.containsKey(id))
              .collect(Collectors.toSet());
      if (!missing.isEmpty()) {
        pageRepository.findByIds(missing).forEach(page -> loaded.put(page.getId(), page));
      }
      for (int i = 0; i < cursors.size(); i++) {
        Page current = cursors.get(i);
        Page parent = current == null ? null : loaded.get(current.getParentId());
        cursors.set(i, parent);
        if (parent != null) {
          result.get(i).add(0, new PageRef(parent.getId(), parent.getTitle()));
        }
      }
      if (cursors.stream().allMatch(Objects::isNull)) {
        break;
      }
    }
    return result;
  }
}
