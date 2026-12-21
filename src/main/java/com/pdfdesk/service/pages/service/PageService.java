package com.pdfdesk.service.pages.service;

import com.pdfdesk.service.assets.dto.AssetUrl;
import com.pdfdesk.service.assets.service.AssetUrlService;
import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.pages.dto.CreatePageInput;
import com.pdfdesk.service.pages.dto.PageIconInput;
import com.pdfdesk.service.pages.dto.UpdatePageInput;
import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.model.PageIcon;
import com.pdfdesk.service.pages.model.PageIconType;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.repository.PageUpdate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PageService {
  private static final int MAX_RESULTS = 50;
  private static final int MAX_ICON_LENGTH = 100;
  private static final Pattern UUID_FORMAT =
      Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

  private final PageRepository pageRepository;
  private final PageContentRepository contentRepository;
  private final PageTreeService pageTreeService;
  private final PageGuard pageGuard;
  private final AssetUrlService assetUrlService;

  public List<Page> children(String ownerId, String parentId) {
    if (parentId == null) {
      return pageRepository.findActiveChildren(ownerId, Page.ROOT);
    }
    pageGuard.requireOwned(ownerId, parentId);
    return pageRepository.findActiveChildren(ownerId, parentId);
  }

  public Page get(String ownerId, String id) {
    return pageGuard.requireOwned(ownerId, id);
  }

  public List<Page> favorites(String ownerId) {
    return pageRepository.findFavorites(ownerId);
  }

  public List<Page> recent(String ownerId, int limit) {
    return pageRepository.findRecent(ownerId, clampLimit(limit));
  }

  public List<Page> search(String ownerId, String query, int limit) {
    String normalized = PageTitles.normalizeForSearch(query);
    if (normalized.isEmpty()) {
      return List.of();
    }
    return pageRepository.search(ownerId, normalized, clampLimit(limit));
  }

  public List<Page> trashed(String ownerId) {
    return pageRepository.findTrashedRoots(ownerId);
  }

  private static int clampLimit(int limit) {
    return Math.max(1, Math.min(limit, MAX_RESULTS));
  }

  /** Idempotent on the client's id: a retried create returns the page made the first time. */
  public Page create(String ownerId, CreatePageInput input) {
    String id = input.id() == null ? UUID.randomUUID().toString() : input.id();
    if (!UUID_FORMAT.matcher(id).matches()) {
      throw new IllegalArgumentException("id must be a UUID");
    }
    String position = PagePositions.validate(input.position());
    String title = PageTitles.clean(input.title());

    Optional<Page> existing = findExisting(ownerId, id);
    if (existing.isPresent()) {
      return existing.get();
    }
    String parentId = Page.ROOT;
    if (input.parentId() != null) {
      parentId = pageGuard.requireActive(ownerId, input.parentId()).getId();
    }

    String now = Instant.now().toString();
    Page page = newPage(ownerId, id, parentId, position, title, now);
    if (pageRepository.create(page, PageContent.empty(id, ownerId, now))) {
      return page;
    }
    // Either the same create won a race, or the parent was trashed or deleted since the check.
    return findExisting(ownerId, id).orElseThrow(() -> parentGone(page));
  }

  private Optional<Page> findExisting(String ownerId, String id) {
    Page page = pageRepository.findById(id);
    if (page != null && !ownerId.equals(page.getOwnerId())) {
      throw new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    return Optional.ofNullable(page);
  }

  private PageException parentGone(Page page) {
    if (!Page.ROOT.equals(page.getParentId())) {
      pageGuard.requireActive(page.getOwnerId(), page.getParentId());
    }
    return new PageException(PageErrorCode.PAGE_NOT_FOUND);
  }

  private static Page newPage(
      String ownerId, String id, String parentId, String position, String title, String now) {
    Page page = new Page();
    page.setId(id);
    page.setOwnerId(ownerId);
    page.setParentId(parentId);
    page.setOwnerParent(Page.ownerParentKey(ownerId, parentId));
    page.setPosition(position);
    page.setTitle(title);
    page.setTitleSearch(PageTitles.normalizeForSearch(title));
    page.setIsFavorite(false);
    page.setHasChildren(false);
    page.setFullWidth(false);
    page.setCreatedAt(now);
    page.setUpdatedAt(now);
    return page;
  }

  public Page update(String ownerId, String id, UpdatePageInput input) {
    Page page = pageGuard.requireActive(ownerId, id);
    String now = Instant.now().toString();
    PageUpdate update = new PageUpdate();

    input
        .title()
        .asOptional()
        .map(PageTitles::clean)
        .ifPresent(
            title ->
                update
                    .set("title", title)
                    .set("titleSearch", PageTitles.normalizeForSearch(title)));
    if (!input.icon().isOmitted()) {
      update.icon(toIcon(ownerId, input.icon().value()));
    }
    if (!input.coverAssetId().isOmitted()) {
      String coverAssetId = input.coverAssetId().value();
      update.set(
          "coverAssetId",
          coverAssetId == null ? null : assetUrlService.requireReady(ownerId, coverAssetId));
    }
    input
        .isFavorite()
        .asOptional()
        .filter(favorite -> !favorite.equals(page.getIsFavorite()))
        .ifPresent(
            favorite ->
                update.set("isFavorite", favorite).set("favoritedAt", favorite ? now : null));
    input.fullWidth().asOptional().ifPresent(fullWidth -> update.set("fullWidth", fullWidth));

    if (update.isEmpty()) {
      return page;
    }
    return pageGuard.updateActive(ownerId, id, update.set("updatedAt", now));
  }

  private PageIcon toIcon(String ownerId, PageIconInput input) {
    if (input == null) {
      return null;
    }
    if (input.type() == PageIconType.ASSET) {
      assetUrlService.requireReady(ownerId, input.value());
    }
    if (input.value().isBlank() || input.value().length() > MAX_ICON_LENGTH) {
      throw new IllegalArgumentException("icon.value must be 1 to 100 characters");
    }
    return new PageIcon(input.type(), input.value());
  }

  /** For pages of one user. Pages without a cover that can be shown are left out. */
  public Map<Page, String> coverUrls(List<Page> pages) {
    List<Page> covered = pages.stream().filter(page -> page.getCoverAssetId() != null).toList();
    if (covered.isEmpty()) {
      return Map.of();
    }
    Map<String, String> urls =
        assetUrlService
            .sign(covered.get(0).getOwnerId(), covered.stream().map(Page::getCoverAssetId).toList())
            .stream()
            .collect(Collectors.toMap(AssetUrl::id, AssetUrl::url));
    Map<Page, String> result = new HashMap<>();
    for (Page page : covered) {
      String url = urls.get(page.getCoverAssetId());
      if (url != null) {
        result.put(page, url);
      }
    }
    return result;
  }

  public boolean markOpened(String ownerId, String id) {
    pageGuard.updateActive(
        ownerId, id, new PageUpdate().set("lastOpenedAt", Instant.now().toString()));
    return true;
  }

  /**
   * Copies the page and its content, not its children, right after the original. Images are shared,
   * not copied.
   */
  public Page duplicate(String ownerId, String id) {
    Page original = pageGuard.requireActive(ownerId, id);
    String now = Instant.now().toString();
    String copyId = UUID.randomUUID().toString();
    Page copy =
        newPage(
            ownerId,
            copyId,
            original.getParentId(),
            positionAfter(original),
            PageTitles.copyOf(original.getTitle()),
            now);
    copy.setIcon(original.getIcon());
    copy.setCoverAssetId(original.getCoverAssetId());
    copy.setFullWidth(original.getFullWidth());

    // Before the copy exists, so deleting the original can never take the copy's images with it.
    pageGuard.updateActive(ownerId, id, new PageUpdate().set("assetsSharedAt", now));
    PageContent content = contentRepository.findByPageId(id);
    PageContent copiedContent =
        content == null ? PageContent.empty(copyId, ownerId, now) : content.copyFor(copyId, now);
    if (!pageRepository.create(copy, copiedContent)) {
      throw parentGone(copy);
    }
    return copy;
  }

  private String positionAfter(Page original) {
    String ownerId = original.getOwnerId();
    List<Page> siblings =
        new ArrayList<>(pageRepository.findChildren(ownerId, original.getParentId()));
    siblings.removeIf(sibling -> sibling.getId().equals(original.getId()));
    Optional<String> position =
        PagePositions.between(original.getPosition(), nextPosition(original, siblings));
    if (position.isPresent()) {
      return position.get();
    }
    // No usable key in that gap: renumber the siblings, which always leaves room.
    siblings.add(original);
    siblings.sort(Comparator.comparing(Page::getPosition));
    pageTreeService.rebalance(ownerId, siblings);
    return PagePositions.between(original.getPosition(), nextPosition(original, siblings))
        .orElseThrow();
  }

  private static String nextPosition(Page page, List<Page> siblings) {
    return siblings.stream()
        .map(Page::getPosition)
        .filter(position -> position.compareTo(page.getPosition()) > 0)
        .min(Comparator.naturalOrder())
        .orElse(null);
  }
}
