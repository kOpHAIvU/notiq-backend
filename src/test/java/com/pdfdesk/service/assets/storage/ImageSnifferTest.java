package com.pdfdesk.service.assets.storage;

import static com.pdfdesk.service.assets.ImageFixtures.image;
import static com.pdfdesk.service.assets.ImageFixtures.jpegWithMetadata;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ImageSnifferTest {
  private static final String WEBP_LOSSY =
      "UklGRkQAAABXRUJQVlA4IDgAAACwBACdASosARQAPm02mUmkIyKhIOgAgA2JaQAAB3ZVfL3GnvJvp06dOnTp06b4AP77"
          + "eMAAAAAAAA==";
  private static final String WEBP_LOSSLESS =
      "UklGRiYAAABXRUJQVlA4TBoAAAAvK8EEAAdQgVQIIAAKmv7HABLC//lSRP9Tew==";
  private static final String WEBP_WITH_ALPHA =
      "UklGRmgAAABXRUJQVlA4WAoAAAAQAAAAKwEAEwAAQUxQSAoAAAABB9CEiAhERP8DVlA4IDgAAACwBACdASosARQAPm02"
          + "mUmkIyKhIOgAgA2JaQAAB3ZVfL3GnvJvp06dOnTp06b4AP77eMAAAAAAAA==";

  @Test
  void readsPngJpegAndGif() {
    assertThat(ImageSniffer.sniff(image("png", 300, 20)))
        .contains(new ImageInfo(ImageType.PNG, 300, 20));
    assertThat(ImageSniffer.sniff(image("jpg", 300, 20)))
        .contains(new ImageInfo(ImageType.JPEG, 300, 20));
    assertThat(ImageSniffer.sniff(image("gif", 300, 20)))
        .contains(new ImageInfo(ImageType.GIF, 300, 20));
  }

  @ParameterizedTest
  @ValueSource(strings = {WEBP_LOSSY, WEBP_LOSSLESS, WEBP_WITH_ALPHA})
  void readsEveryKindOfWebp(String base64) {
    assertThat(ImageSniffer.sniff(Base64.getDecoder().decode(base64)))
        .contains(new ImageInfo(ImageType.WEBP, 300, 20));
  }

  @Test
  void aJpegCutBeforeItsDimensionsIsRecognizedButNotMeasured() {
    byte[] photo = jpegWithMetadata(300, 20, 2);
    byte[] start = Arrays.copyOf(photo, 64 * 1024);

    assertThat(ImageSniffer.isJpeg(start)).isTrue();
    assertThat(ImageSniffer.sniff(start)).isEmpty();
    assertThat(ImageSniffer.sniff(photo)).contains(new ImageInfo(ImageType.JPEG, 300, 20));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "GIF89a",
        "<html><body><script>alert(1)</script></body></html>",
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"></svg>",
        "\0\0\0\u0018ftypheic\0\0\0\0mif1heic\0\0\0\0\0\0\0\0\0\0\0\0",
        "RIFF\0\0\0\0WAVEfmt \0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0"
      })
  void refusesEverythingElse(String content) {
    assertThat(ImageSniffer.sniff(content.getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
  }

  @Test
  void brokenImagesAreRefusedWithoutFailing() {
    byte[] zeroWidth = image("png", 300, 20);
    Arrays.fill(zeroWidth, 16, 20, (byte) 0);
    assertThat(ImageSniffer.sniff(zeroWidth)).isEmpty();

    byte[] jpeg = image("jpg", 300, 20);
    for (int length = 0; length < 100; length++) {
      assertThat(ImageSniffer.sniff(Arrays.copyOf(jpeg, length))).isEmpty();
    }
  }
}
