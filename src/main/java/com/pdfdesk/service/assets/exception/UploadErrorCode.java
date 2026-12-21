package com.pdfdesk.service.assets.exception;

import lombok.Getter;

@Getter
public enum UploadErrorCode {
  UPLOAD_TYPE_NOT_ALLOWED(301, "This file type isn't supported."),
  UPLOAD_TOO_LARGE(302, "This image is too large."),
  UPLOAD_NOT_FOUND(303, "Upload not found."),
  UPLOAD_VERIFY_FAILED(304, "The uploaded file isn't the image that was announced."),
  UPLOAD_RATE_LIMITED(305, "Too many uploads. Try again later.");

  private final int code;
  private final String message;

  UploadErrorCode(int code, String message) {
    this.code = code;
    this.message = message;
  }
}
