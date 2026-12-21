package com.pdfdesk.service.assets.service;

import com.pdfdesk.service.assets.dto.AssetUrl;
import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.model.AssetStatus;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageStorage;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Short-lived links to images, for their owner only. */
@Service
public class AssetUrlService {
  private static final int MAX_IDS = 100;

  private final AssetRepository assetRepository;
  private final ImageStorage storage;
  private final Duration ttl;

  public AssetUrlService(
      AssetRepository assetRepository,
      ImageStorage storage,
      @Value("${upload.asset-url-ttl:1h}") Duration ttl) {
    this.assetRepository = assetRepository;
    this.storage = storage;
    this.ttl = ttl;
  }

  /** {@link #sign} for ids that come from the client. */
  public List<AssetUrl> urls(String ownerId, List<String> ids) {
    if (ids.size() > MAX_IDS) {
      throw new IllegalArgumentException("At most 100 ids at a time");
    }
    return sign(ownerId, ids);
  }

  /** Leaves out ids that are unknown, someone else's or not ready. */
  public List<AssetUrl> sign(String ownerId, Collection<String> ids) {
    Set<String> unique = new LinkedHashSet<>(ids);
    unique.removeIf(String::isBlank);
    if (unique.isEmpty()) {
      return List.of();
    }
    String expiresAt = Instant.now().plus(ttl).toString();
    return assetRepository.findByIds(unique).stream()
        .filter(asset -> isReady(ownerId, asset))
        .map(
            asset ->
                new AssetUrl(
                    asset.getId(),
                    storage.presignGet(asset.getKey(), asset.getContentType(), ttl),
                    expiresAt))
        .toList();
  }

  /** For covers and icons, which may only point at an image that can be shown. */
  public String requireReady(String ownerId, String id) {
    Asset asset = id.isBlank() ? null : assetRepository.findById(id);
    if (asset == null || !isReady(ownerId, asset)) {
      throw new IllegalArgumentException("Unknown asset");
    }
    return id;
  }

  private static boolean isReady(String ownerId, Asset asset) {
    return ownerId.equals(asset.getOwnerId()) && asset.getStatus() == AssetStatus.READY;
  }
}
