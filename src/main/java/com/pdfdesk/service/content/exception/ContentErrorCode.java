package com.pdfdesk.service.content.exception;

import lombok.Getter;

@Getter
public enum ContentErrorCode {
  PAGE_VERSION_CONFLICT(211, "This page was changed somewhere else."),
  PAGE_TOO_LARGE(212, "This page is too large to save."),
  SAVE_RATE_LIMITED(213, "Too many saves. Try again in a moment."),
  INVALID_DOCUMENT(221, "This document isn't valid."),
  DOCUMENT_TOO_DEEP(222, "This document has too many levels of nesting."),
  DOCUMENT_TOO_LARGE(223, "This document is too large.");

  private final int code;
  private final String message;

  ContentErrorCode(int code, String message) {
    this.code = code;
    this.message = message;
  }
}
