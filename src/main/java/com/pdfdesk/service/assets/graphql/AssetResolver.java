package com.pdfdesk.service.assets.graphql;

import com.pdfdesk.service.assets.dto.AssetUrl;
import com.pdfdesk.service.assets.dto.CreateImageUploadInput;
import com.pdfdesk.service.assets.dto.ImageUpload;
import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.service.AssetUrlService;
import com.pdfdesk.service.assets.service.UploadService;
import com.pdfdesk.service.security.CurrentUserProvider;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class AssetResolver {
  private final UploadService uploadService;
  private final AssetUrlService assetUrlService;
  private final CurrentUserProvider currentUserProvider;

  @QueryMapping
  public List<AssetUrl> assetUrls(@Argument List<String> ids) {
    return assetUrlService.urls(currentUserProvider.requireCurrentUserId(), ids);
  }

  @MutationMapping
  public ImageUpload createImageUpload(@Argument CreateImageUploadInput input) {
    return uploadService.create(currentUserProvider.requireCurrentUserId(), input);
  }

  @MutationMapping
  public Asset completeImageUpload(@Argument String uploadId) {
    return uploadService.complete(currentUserProvider.requireCurrentUserId(), uploadId);
  }
}
