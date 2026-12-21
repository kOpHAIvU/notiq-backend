package com.pdfdesk.service.content.dto;

/**
 * @param removedValues how many unsafe or unknown values were not stored; sent as a response
 *     extension, not a field
 */
public record SaveResult(int version, String updatedAt, int removedValues) {}
