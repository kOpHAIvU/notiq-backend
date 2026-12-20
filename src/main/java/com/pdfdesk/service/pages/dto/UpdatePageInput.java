package com.pdfdesk.service.pages.dto;

import org.springframework.graphql.data.ArgumentValue;

/**
 * Partial update: an omitted field is left alone. An explicit {@code null} clears {@code icon} and
 * {@code coverAssetId}, and is ignored for the other fields.
 */
public record UpdatePageInput(
    ArgumentValue<String> title,
    ArgumentValue<PageIconInput> icon,
    ArgumentValue<String> coverAssetId,
    ArgumentValue<Boolean> isFavorite,
    ArgumentValue<Boolean> fullWidth) {}
