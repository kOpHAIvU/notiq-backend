package com.pdfdesk.service.assets.dto;

import java.util.Map;

/** Where and how the browser posts the file: every field, then {@code file} last. */
public record ImageUpload(
    String uploadId, String url, Map<String, String> fields, String expiresAt) {}
