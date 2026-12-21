package com.pdfdesk.service.assets.storage;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The images we accept. SVG is left out on purpose: it can carry scripts. */
@Getter
@RequiredArgsConstructor
public enum ImageType {
  PNG("image/png", "png"),
  JPEG("image/jpeg", "jpg"),
  GIF("image/gif", "gif"),
  WEBP("image/webp", "webp");

  private final String contentType;
  private final String extension;

  public static Optional<ImageType> of(String contentType) {
    return Arrays.stream(values()).filter(t -> t.contentType.equals(contentType)).findFirst();
  }

  public static List<String> contentTypes() {
    return Arrays.stream(values()).map(ImageType::getContentType).toList();
  }
}
