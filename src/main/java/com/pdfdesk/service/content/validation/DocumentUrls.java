package com.pdfdesk.service.content.validation;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** Which URLs a document may contain. */
final class DocumentUrls {
  static final int MAX_LENGTH = 2_048;

  private static final Pattern ASSET =
      Pattern.compile(
          "notiq-asset://[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
          Pattern.CASE_INSENSITIVE);

  private DocumentUrls() {}

  static boolean isSafeImage(String url) {
    if (url.length() > MAX_LENGTH) {
      return false;
    }
    if (ASSET.matcher(url).matches()) {
      return true;
    }
    URI uri = parse(url);
    return uri != null
        && "https".equalsIgnoreCase(uri.getScheme())
        && uri.getRawAuthority() != null;
  }

  static boolean isSafeLink(String url) {
    if (isSafeImage(url)) {
      return true;
    }
    if (url.length() > MAX_LENGTH) {
      return false;
    }
    URI uri = parse(url);
    return uri != null && "mailto".equalsIgnoreCase(uri.getScheme());
  }

  private static URI parse(String url) {
    try {
      return new URI(url);
    } catch (URISyntaxException ex) {
      return null;
    }
  }
}
