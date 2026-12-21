package com.pdfdesk.service.assets.model;

public enum AssetStatus {
  /** Created with the upload form; the object may not exist yet. */
  PENDING,
  /** The stored object was checked and can be shown. */
  READY
}
