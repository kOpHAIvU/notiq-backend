package com.pdfdesk.service.pages.repository;

/**
 * What happened to a save of a page's content.
 *
 * @param currentVersion the stored version, only for {@code STALE_VERSION}; null when there is no
 *     content at all
 */
public record ContentSave(Status status, Integer currentVersion) {

  public enum Status {
    SAVED,
    /** The page is missing, someone else's or trashed. */
    PAGE_REFUSED,
    STALE_VERSION
  }

  static ContentSave of(Status status) {
    return new ContentSave(status, null);
  }
}
