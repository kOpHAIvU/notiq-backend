package com.pdfdesk.service.content.dto;

import java.util.List;

/**
 * The GraphQL {@code PageContent}.
 *
 * @param blocks plain lists and maps, which is what the JSON scalar can write
 * @param unreadable the stored document is broken, so {@code blocks} is empty instead
 */
public record PageDocument(
    int version, List<Object> blocks, String updatedAt, boolean unreadable) {}
