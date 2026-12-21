package com.pdfdesk.service.content.validation;

import com.fasterxml.jackson.databind.node.ArrayNode;

/**
 * A document that is safe to store.
 *
 * @param removedValues how many keys, props, styles and URLs were dropped or replaced
 */
public record ValidatedDocument(ArrayNode blocks, int removedValues) {}
