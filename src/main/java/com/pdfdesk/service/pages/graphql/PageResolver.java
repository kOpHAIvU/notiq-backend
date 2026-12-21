package com.pdfdesk.service.pages.graphql;

import com.pdfdesk.service.pages.dto.CreatePageInput;
import com.pdfdesk.service.pages.dto.PageRef;
import com.pdfdesk.service.pages.dto.UpdatePageInput;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.service.PageService;
import com.pdfdesk.service.pages.service.PageTreeService;
import com.pdfdesk.service.security.CurrentUserProvider;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class PageResolver {
  // For an explicit `limit: null`; an omitted limit gets the schema's default.
  private static final int DEFAULT_RECENT = 8;
  private static final int DEFAULT_SEARCH = 20;

  private final PageService pageService;
  private final PageTreeService pageTreeService;
  private final CurrentUserProvider currentUserProvider;

  @QueryMapping
  public List<Page> pages(@Argument String parentId) {
    return pageService.children(me(), parentId);
  }

  @QueryMapping
  public Page page(@Argument String id) {
    return pageService.get(me(), id);
  }

  @QueryMapping
  public List<Page> favorites() {
    return pageService.favorites(me());
  }

  @QueryMapping
  public List<Page> recentPages(@Argument Optional<Integer> limit) {
    return pageService.recent(me(), limit.orElse(DEFAULT_RECENT));
  }

  @QueryMapping
  public List<Page> searchPages(@Argument String query, @Argument Optional<Integer> limit) {
    return pageService.search(me(), query, limit.orElse(DEFAULT_SEARCH));
  }

  @QueryMapping
  public List<Page> trashedPages() {
    return pageService.trashed(me());
  }

  @MutationMapping
  public Page createPage(@Argument CreatePageInput input) {
    return pageService.create(me(), input);
  }

  @MutationMapping
  public Page updatePage(@Argument String id, @Argument UpdatePageInput input) {
    return pageService.update(me(), id, input);
  }

  @MutationMapping
  public Page movePage(@Argument String id, @Argument String parentId, @Argument String position) {
    return pageTreeService.move(me(), id, parentId, position);
  }

  @MutationMapping
  public Page duplicatePage(@Argument String id) {
    return pageService.duplicate(me(), id);
  }

  @MutationMapping
  public boolean markPageOpened(@Argument String id) {
    return pageService.markOpened(me(), id);
  }

  @MutationMapping
  public Page trashPage(@Argument String id) {
    return pageTreeService.trash(me(), id);
  }

  @MutationMapping
  public Page restorePage(@Argument String id) {
    return pageTreeService.restore(me(), id);
  }

  @MutationMapping
  public boolean deletePageForever(@Argument String id) {
    pageTreeService.deleteForever(me(), id);
    return true;
  }

  @SchemaMapping
  public String parentId(Page page) {
    return Page.ROOT.equals(page.getParentId()) ? null : page.getParentId();
  }

  /** A map, because a batch mapping that returns a list fails on null elements. */
  @BatchMapping
  public Map<Page, String> coverUrl(List<Page> pages) {
    return pageService.coverUrls(pages);
  }

  @BatchMapping
  public List<List<PageRef>> ancestors(List<Page> pages) {
    return pageTreeService.ancestors(pages);
  }

  private String me() {
    return currentUserProvider.requireCurrentUserId();
  }
}
