package com.pdfdesk.service.assets;

import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.model.AssetStatus;

public final class AssetFixtures {
  private AssetFixtures() {}

  public static Asset pending(String id, String ownerId) {
    Asset asset = new Asset();
    asset.setId(id);
    asset.setOwnerId(ownerId);
    asset.setPageId("p");
    asset.setKey("key-" + id);
    asset.setContentType("image/png");
    asset.setSize(1000L);
    asset.setStatus(AssetStatus.PENDING);
    asset.setPendingSince("2026-12-01T00:00:00Z");
    asset.setCreatedAt("2026-12-01T00:00:00Z");
    return asset;
  }

  public static Asset ready(String id, String ownerId) {
    Asset asset = pending(id, ownerId);
    asset.setStatus(AssetStatus.READY);
    asset.setPendingSince(null);
    asset.setWidth(3);
    asset.setHeight(2);
    return asset;
  }
}
