package com.pdfdesk.service.assets.exception;

import java.util.Map;
import lombok.Getter;

@Getter
public class UploadException extends RuntimeException {
  private final int code;

  /** Extra GraphQL error extensions, next to {@code code}. */
  private final transient Map<String, Object> details;

  public UploadException(UploadErrorCode errorCode) {
    this(errorCode, Map.of());
  }

  public UploadException(UploadErrorCode errorCode, Map<String, Object> details) {
    super(errorCode.getMessage());
    this.code = errorCode.getCode();
    this.details = details;
  }
}
