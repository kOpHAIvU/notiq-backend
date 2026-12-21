package com.pdfdesk.service.assets.service;

import com.pdfdesk.service.assets.dto.CreateImageUploadInput;
import com.pdfdesk.service.assets.dto.ImageUpload;
import com.pdfdesk.service.assets.exception.UploadErrorCode;
import com.pdfdesk.service.assets.exception.UploadException;
import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.model.AssetStatus;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageInfo;
import com.pdfdesk.service.assets.storage.ImageSniffer;
import com.pdfdesk.service.assets.storage.ImageStorage;
import com.pdfdesk.service.assets.storage.ImageType;
import com.pdfdesk.service.assets.storage.PostForm;
import com.pdfdesk.service.assets.storage.StoredObject;
import com.pdfdesk.service.pages.service.PageGuard;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Lets the browser upload straight to S3, then checks what arrived. */
@Service
public class UploadService {
  private static final int MAX_FILE_NAME = 255;
  private static final int MAX_SIDE = 12_000;
  private static final int SNIFF_BYTES = 64 * 1024;

  /** For JPEGs whose metadata (thumbnails, color profiles) is longer than the first read. */
  private static final int LONG_SNIFF_BYTES = 1024 * 1024;

  private final AssetRepository assetRepository;
  private final ImageStorage storage;
  private final PageGuard pageGuard;
  private final UploadRateLimiter rateLimiter;
  private final long maxBytes;
  private final Duration urlTtl;

  public UploadService(
      AssetRepository assetRepository,
      ImageStorage storage,
      PageGuard pageGuard,
      UploadRateLimiter rateLimiter,
      @Value("${upload.max-image-bytes:10485760}") long maxBytes,
      @Value("${upload.url-ttl:5m}") Duration urlTtl) {
    this.assetRepository = assetRepository;
    this.storage = storage;
    this.pageGuard = pageGuard;
    this.rateLimiter = rateLimiter;
    this.maxBytes = maxBytes;
    this.urlTtl = urlTtl;
  }

  public ImageUpload create(String ownerId, CreateImageUploadInput input) {
    pageGuard.requireActive(ownerId, input.pageId());
    ImageType type = validate(input);
    Instant now = Instant.now();
    rateLimiter.acquire(ownerId, now);

    Asset asset = pendingAsset(ownerId, input, type, now);
    assetRepository.create(asset);
    Instant expiresAt = now.plus(urlTtl);
    PostForm form =
        storage.presignUpload(asset.getKey(), type.getContentType(), input.size(), expiresAt);
    return new ImageUpload(asset.getId(), form.url(), form.fields(), expiresAt.toString());
  }

  private ImageType validate(CreateImageUploadInput input) {
    ImageType type =
        ImageType.of(input.contentType())
            .orElseThrow(
                () ->
                    new UploadException(
                        UploadErrorCode.UPLOAD_TYPE_NOT_ALLOWED,
                        Map.of("allowed", ImageType.contentTypes())));
    if (input.size() < 1) {
      throw new IllegalArgumentException("size must be at least 1");
    }
    if (input.size() > maxBytes) {
      throw new UploadException(UploadErrorCode.UPLOAD_TOO_LARGE, Map.of("limitBytes", maxBytes));
    }
    if (input.fileName().length() > MAX_FILE_NAME) {
      throw new IllegalArgumentException("fileName must be at most 255 characters");
    }
    return type;
  }

  private static Asset pendingAsset(
      String ownerId, CreateImageUploadInput input, ImageType type, Instant now) {
    String id = UUID.randomUUID().toString();
    Asset asset = new Asset();
    asset.setId(id);
    asset.setOwnerId(ownerId);
    asset.setPageId(input.pageId());
    asset.setPurpose(input.purpose());
    asset.setKey("u/%s/p/%s/%s.%s".formatted(ownerId, input.pageId(), id, type.getExtension()));
    asset.setFileName(input.fileName());
    asset.setContentType(type.getContentType());
    asset.setSize((long) input.size());
    asset.setStatus(AssetStatus.PENDING);
    asset.setPendingSince(now.toString());
    asset.setCreatedAt(now.toString());
    return asset;
  }

  /** Idempotent: completing again returns the same asset. */
  public Asset complete(String ownerId, String uploadId) {
    Asset asset = requireOwned(ownerId, uploadId);
    if (asset.getStatus() == AssetStatus.READY) {
      return asset;
    }
    StoredObject object =
        storage
            .find(asset.getKey())
            .orElseThrow(() -> new UploadException(UploadErrorCode.UPLOAD_VERIFY_FAILED));
    Optional<ImageInfo> image = verify(asset, object);
    if (image.isEmpty()) {
      storage.delete(List.of(asset.getKey()));
      throw new UploadException(UploadErrorCode.UPLOAD_VERIFY_FAILED);
    }

    // Tag first: a READY asset whose object still says pending would lose its image in a day.
    storage.markReady(asset.getKey());
    asset.setSize(object.size());
    asset.setWidth(image.get().width());
    asset.setHeight(image.get().height());
    asset.setStatus(AssetStatus.READY);
    asset.setPendingSince(null);
    return assetRepository.completePending(asset) ? asset : completedElsewhere(asset);
  }

  private Asset requireOwned(String ownerId, String id) {
    Asset asset = id.isBlank() ? null : assetRepository.findById(id);
    if (asset == null || !ownerId.equals(asset.getOwnerId())) {
      throw new UploadException(UploadErrorCode.UPLOAD_NOT_FOUND);
    }
    return asset;
  }

  private Optional<ImageInfo> verify(Asset declared, StoredObject object) {
    if (object.size() > declared.getSize()
        || !declared.getContentType().equals(object.contentType())) {
      return Optional.empty();
    }
    return sniff(declared.getKey(), object.size())
        .filter(image -> image.type().getContentType().equals(declared.getContentType()))
        .filter(image -> image.width() <= MAX_SIDE && image.height() <= MAX_SIDE);
  }

  private Optional<ImageInfo> sniff(String key, long size) {
    byte[] start = storage.readStart(key, SNIFF_BYTES);
    Optional<ImageInfo> image = ImageSniffer.sniff(start);
    if (image.isEmpty() && size > SNIFF_BYTES && ImageSniffer.isJpeg(start)) {
      return ImageSniffer.sniff(storage.readStart(key, LONG_SNIFF_BYTES));
    }
    return image;
  }

  /** Another request completed it first, or its page was deleted and the object must go too. */
  private Asset completedElsewhere(Asset asset) {
    Asset current = assetRepository.findById(asset.getId());
    if (current == null) {
      storage.delete(List.of(asset.getKey()));
      throw new UploadException(UploadErrorCode.UPLOAD_NOT_FOUND);
    }
    return current;
  }
}
