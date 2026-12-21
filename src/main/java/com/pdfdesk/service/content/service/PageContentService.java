package com.pdfdesk.service.content.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pdfdesk.service.content.dto.PageDocument;
import com.pdfdesk.service.content.dto.SaveResult;
import com.pdfdesk.service.content.exception.ContentErrorCode;
import com.pdfdesk.service.content.exception.ContentException;
import com.pdfdesk.service.content.model.Gzip;
import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.content.validation.DocumentValidator;
import com.pdfdesk.service.content.validation.ValidatedDocument;
import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.ContentSave;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.service.PageGuard;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class PageContentService {
  /** Checked on save too, so everything that was stored can be read back. */
  static final int MAX_UNCOMPRESSED_BYTES = 10 * 1024 * 1024;

  /** Page ids are UUIDs. Anything longer could also be too long for a DynamoDB key. */
  private static final int PAGE_ID_LENGTH = 36;

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final TypeReference<List<Object>> BLOCKS = new TypeReference<>() {};

  private final PageContentRepository contentRepository;
  private final PageRepository pageRepository;
  private final PageGuard pageGuard;
  private final DocumentValidator validator;
  private final SaveRateLimiter rateLimiter;
  private final int maxCompressedBytes;

  public PageContentService(
      PageContentRepository contentRepository,
      PageRepository pageRepository,
      PageGuard pageGuard,
      DocumentValidator validator,
      SaveRateLimiter rateLimiter,
      @Value("${content.max-compressed-bytes:358400}") int maxCompressedBytes) {
    this.contentRepository = contentRepository;
    this.pageRepository = pageRepository;
    this.pageGuard = pageGuard;
    this.validator = validator;
    this.rateLimiter = rateLimiter;
    this.maxCompressedBytes = maxCompressedBytes;
  }

  /** Stores the document only if {@code expectedVersion} is still the stored version. */
  public SaveResult save(String ownerId, String pageId, int expectedVersion, Object blocks) {
    if (pageId.length() != PAGE_ID_LENGTH) {
      throw new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    Instant now = Instant.now();
    rateLimiter.acquire(ownerId, pageId, now);

    ValidatedDocument document = validator.validate(JSON.valueToTree(blocks));
    byte[] json = toJson(document.blocks());
    requireAtMost(MAX_UNCOMPRESSED_BYTES, json.length);
    byte[] compressed = Gzip.compress(json);
    requireAtMost(maxCompressedBytes, compressed.length);

    PageContent content =
        PageContent.of(
            pageId, ownerId, expectedVersion + 1, compressed, json.length, now.toString());
    ContentSave save = pageRepository.saveContent(content, expectedVersion);
    if (save.status() != ContentSave.Status.SAVED) {
      throw refusal(ownerId, pageId, save);
    }
    return new SaveResult(content.getVersion(), content.getUpdatedAt(), document.removedValues());
  }

  /** A page error comes first: a conflict on a page that can't be saved would mislead. */
  private RuntimeException refusal(String ownerId, String pageId, ContentSave save) {
    pageGuard.requireActive(ownerId, pageId);
    if (save.status() == ContentSave.Status.PAGE_REFUSED) {
      // Restored since the save was refused.
      return new PageException(PageErrorCode.PAGE_IN_TRASH);
    }
    if (save.currentVersion() == null) {
      return new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    return new ContentException(
        ContentErrorCode.PAGE_VERSION_CONFLICT, Map.of("currentVersion", save.currentVersion()));
  }

  /** Through a String, so half an emoji becomes "?"; writing bytes directly would fail on it. */
  private static byte[] toJson(JsonNode blocks) {
    try {
      return JSON.writeValueAsString(blocks).getBytes(StandardCharsets.UTF_8);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Could not write a validated document", ex);
    }
  }

  private static void requireAtMost(int limitBytes, int size) {
    if (size > limitBytes) {
      throw new ContentException(ContentErrorCode.PAGE_TOO_LARGE, Map.of("limitBytes", limitBytes));
    }
  }

  public PageDocument read(Page page) {
    PageContent content = contentRepository.findByPageId(page.getId());
    if (content == null || !page.getOwnerId().equals(content.getOwnerId())) {
      throw new PageException(PageErrorCode.PAGE_NOT_FOUND);
    }
    try {
      return new PageDocument(content.getVersion(), blocks(content), content.getUpdatedAt(), false);
    } catch (IOException ex) {
      log.error("Unreadable content of page {}", page.getId(), ex);
      return new PageDocument(content.getVersion(), List.of(), content.getUpdatedAt(), true);
    }
  }

  private static List<Object> blocks(PageContent content) throws IOException {
    if (content.getBlocks() == null) {
      throw new IOException("No blocks");
    }
    byte[] json = Gzip.decompress(content.getBlocks().asByteArray(), MAX_UNCOMPRESSED_BYTES);
    List<Object> blocks = JSON.readValue(json, BLOCKS);
    if (blocks == null) {
      throw new IOException("Blocks are null");
    }
    return blocks;
  }
}
