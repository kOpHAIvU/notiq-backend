package com.pdfdesk.service.assets.storage;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Reads an image's real type and dimensions from its first bytes, whatever it claims to be. */
public final class ImageSniffer {
  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
  private static final int HEADER_LENGTH = 30;

  private ImageSniffer() {}

  /** Empty when it isn't a supported image, or its dimensions aren't within {@code data}. */
  public static Optional<ImageInfo> sniff(byte[] data) {
    if (data.length < HEADER_LENGTH) {
      return Optional.empty();
    }
    if (isJpeg(data)) {
      return jpeg(data);
    }
    if (startsWith(data, 0, PNG) && hasAscii(data, 12, "IHDR")) {
      return info(ImageType.PNG, big(data, 16, 4), big(data, 20, 4));
    }
    if (hasAscii(data, 0, "GIF87a") || hasAscii(data, 0, "GIF89a")) {
      return info(ImageType.GIF, little(data, 6, 2), little(data, 8, 2));
    }
    if (hasAscii(data, 0, "RIFF") && hasAscii(data, 8, "WEBP")) {
      return webp(data);
    }
    return Optional.empty();
  }

  /** A JPEG keeps its dimensions after its metadata, so they can be far from the start. */
  public static boolean isJpeg(byte[] data) {
    return data.length >= 3 && big(data, 0, 3) == 0xFFD8FF;
  }

  private static Optional<ImageInfo> jpeg(byte[] data) {
    int at = 2;
    while (at + 9 <= data.length && unsigned(data, at) == 0xFF) {
      int marker = unsigned(data, at + 1);
      if (marker == 0xFF) {
        at++; // padding before a marker
      } else if (isFrameHeader(marker)) {
        return info(ImageType.JPEG, big(data, at + 7, 2), big(data, at + 5, 2));
      } else {
        at += 2 + big(data, at + 2, 2);
      }
    }
    return Optional.empty();
  }

  /** SOF0 to SOF15, without DHT (C4), JPG (C8) and DAC (CC), which share the range. */
  private static boolean isFrameHeader(int marker) {
    return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
  }

  private static Optional<ImageInfo> webp(byte[] data) {
    if (hasAscii(data, 12, "VP8X")) {
      return info(ImageType.WEBP, little(data, 24, 3) + 1, little(data, 27, 3) + 1);
    }
    if (hasAscii(data, 12, "VP8L") && unsigned(data, 20) == 0x2F) {
      int bits = little(data, 21, 4);
      return info(ImageType.WEBP, (bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1);
    }
    if (hasAscii(data, 12, "VP8 ") && big(data, 23, 3) == 0x9D012A) {
      return info(ImageType.WEBP, little(data, 26, 2) & 0x3FFF, little(data, 28, 2) & 0x3FFF);
    }
    return Optional.empty();
  }

  private static Optional<ImageInfo> info(ImageType type, int width, int height) {
    return width > 0 && height > 0
        ? Optional.of(new ImageInfo(type, width, height))
        : Optional.empty();
  }

  private static int unsigned(byte[] data, int at) {
    return data[at] & 0xFF;
  }

  private static int big(byte[] data, int at, int length) {
    int value = 0;
    for (int i = 0; i < length; i++) {
      value = (value << 8) | unsigned(data, at + i);
    }
    return value;
  }

  private static int little(byte[] data, int at, int length) {
    int value = 0;
    for (int i = length - 1; i >= 0; i--) {
      value = (value << 8) | unsigned(data, at + i);
    }
    return value;
  }

  private static boolean hasAscii(byte[] data, int at, String text) {
    return startsWith(data, at, text.getBytes(StandardCharsets.US_ASCII));
  }

  private static boolean startsWith(byte[] data, int at, byte[] expected) {
    for (int i = 0; i < expected.length; i++) {
      if (data[at + i] != expected[i]) {
        return false;
      }
    }
    return true;
  }
}
