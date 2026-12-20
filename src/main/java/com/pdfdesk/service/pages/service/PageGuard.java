package com.pdfdesk.service.pages.service;

import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.repository.PageUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Ownership and trash checks. Someone else's page is reported exactly like a missing one. */
@Component
@RequiredArgsConstructor
public class PageGuard {
  private final PageRepository pageRepository;

  public Page requireOwned(String ownerId, String id) {
    Page page = id == null || id.isBlank() ? null : pageRepository.findById(id);
    if (page == null || !ownerId.equals(page.getOwnerId())) {
      throw new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    return page;
  }

  public Page requireActive(String ownerId, String id) {
    Page page = requireOwned(ownerId, id);
    if (page.getTrashedAt() != null) {
      throw new PageException(PageErrorCode.PAGE_IN_TRASH);
    }
    return page;
  }

  public Page requireTrashedRoot(String ownerId, String id) {
    Page page = requireOwned(ownerId, id);
    if (!Page.isTrashedRoot(page)) {
      throw new PageException(PageErrorCode.PAGE_NOT_TRASHED);
    }
    return page;
  }

  /** Updates an active page, or explains why it can't be. */
  public Page updateActive(String ownerId, String id, PageUpdate update) {
    if (id.isBlank()) {
      throw new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    return pageRepository
        .updateActive(ownerId, id, update)
        .orElseThrow(
            () -> {
              requireActive(ownerId, id);
              return new PageException(PageErrorCode.PAGE_NOT_FOUND);
            });
  }
}
