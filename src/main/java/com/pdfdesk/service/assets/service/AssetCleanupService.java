package com.pdfdesk.service.assets.service;

import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageStorage;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class AssetCleanupService {
  private final AssetRepository assetRepository;
  private final ImageStorage storage;

  /**
   * Deletes the page's images: objects first, so a failure leaves the rows to try again.
   *
   * @param sharedAt when the page was last duplicated, or null. Images from before that are kept,
   *     because the copy shows them too.
   */
  public void deleteForPage(String pageId, String sharedAt) {
    Instant shared = sharedAt == null ? Instant.MIN : Instant.parse(sharedAt);
    List<Asset> assets =
        assetRepository.findByPage(pageId).stream()
            .filter(asset -> Instant.parse(asset.getCreatedAt()).isAfter(shared))
            .toList();
    if (assets.isEmpty()) {
      return;
    }
    storage.delete(assets.stream().map(Asset::getKey).toList());
    assets.forEach(asset -> assetRepository.delete(asset.getId()));
  }

  /** Deletes uploads that were started but never completed. */
  public void deletePendingBefore(Instant cutoff) {
    int deleted = 0;
    int failed = 0;
    for (Asset asset : assetRepository.findPendingBefore(cutoff.toString())) {
      try {
        // The row first: if it was completed since the query, its object must stay.
        if (assetRepository.deletePending(asset.getId())) {
          storage.delete(List.of(asset.getKey()));
          deleted++;
        }
      } catch (RuntimeException ex) {
        failed++;
        log.error("Failed to delete abandoned upload {}", asset.getId(), ex);
      }
    }
    log.info("Abandoned uploads: {} deleted, {} failed", deleted, failed);
  }
}
