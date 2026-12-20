package com.pdfdesk.service.pages.exception;

import lombok.Getter;

@Getter
public class PageException extends RuntimeException {
  private final int code;

  public PageException(PageErrorCode errorCode) {
    super(errorCode.getMessage());
    this.code = errorCode.getCode();
  }
}
