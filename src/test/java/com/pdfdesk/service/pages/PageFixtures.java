package com.pdfdesk.service.pages;

import com.pdfdesk.service.pages.model.Page;

public final class PageFixtures {
  public static final String ME = "me";
  public static final String SOMEONE_ELSE = "someone-else";

  private PageFixtures() {}

  public static Page page(String id, String parentId) {
    Page page = new Page();
    page.setId(id);
    page.setOwnerId(ME);
    page.setParentId(parentId);
    page.setOwnerParent(Page.ownerParentKey(ME, parentId));
    page.setPosition("a0");
    page.setTitle("Title " + id);
    page.setIsFavorite(false);
    page.setHasChildren(false);
    page.setFullWidth(false);
    return page;
  }

  public static Page trashed(Page page, String rootId) {
    page.setTrashedAt("2026-12-01T00:00:00Z");
    page.setTrashedRootId(rootId);
    return page;
  }
}
