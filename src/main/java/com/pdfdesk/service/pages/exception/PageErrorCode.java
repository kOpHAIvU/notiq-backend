package com.pdfdesk.service.pages.exception;

import lombok.Getter;

@Getter
public enum PageErrorCode {
  PAGE_NOT_FOUND(201, "Page not found."),
  PAGE_IN_TRASH(202, "This page is in Trash."),
  INVALID_MOVE(203, "A page can't be moved into itself or one of its sub-pages."),
  PAGE_TITLE_TOO_LONG(204, "The page title is too long."),
  PAGE_NOT_TRASHED(205, "This page isn't in Trash."),
  INVALID_POSITION(206, "Invalid page position.");

  private final int code;
  private final String message;

  PageErrorCode(int code, String message) {
    this.code = code;
    this.message = message;
  }
}
