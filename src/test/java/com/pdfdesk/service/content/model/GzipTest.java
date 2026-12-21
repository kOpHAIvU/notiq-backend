package com.pdfdesk.service.content.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class GzipTest {

  @Test
  void vietnameseTextAndEmojiSurviveARoundTrip() throws IOException {
    byte[] text = "Tiếng Việt: Đường phố Hà Nội, ngày mưa 🌧️".getBytes(StandardCharsets.UTF_8);

    assertThat(Gzip.decompress(Gzip.compress(text), text.length)).isEqualTo(text);
  }

  @Test
  void unpackingStopsAtTheLimit() throws IOException {
    byte[] bomb = Gzip.compress(new byte[1_000_000]);

    assertThat(bomb.length).isLessThan(2_000);
    assertThat(Gzip.decompress(bomb, 1_000_000)).hasSize(1_000_000);
    assertThatThrownBy(() -> Gzip.decompress(bomb, 999_999)).isInstanceOf(IOException.class);
  }
}
