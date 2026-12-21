package com.pdfdesk.service.assets.dto;

import com.pdfdesk.service.assets.model.AssetPurpose;

public record CreateImageUploadInput(
    String pageId, AssetPurpose purpose, String fileName, String contentType, int size) {}
