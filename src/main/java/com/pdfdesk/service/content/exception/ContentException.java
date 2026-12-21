package com.pdfdesk.service.content.exception;

import java.util.Map;
import lombok.Getter;

@Getter
public class ContentException extends RuntimeException {
  private final int code;

  /** Extra GraphQL error extensions, next to {@code code}. */
  private final transient Map<String, Object> details;

  public ContentException(ContentErrorCode errorCode) {
    this(errorCode, Map.of());
  }

  public ContentException(ContentErrorCode errorCode, Map<String, Object> details) {
    super(errorCode.getMessage());
    this.code = errorCode.getCode();
    this.details = details;
  }
}
