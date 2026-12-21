package com.pdfdesk.service.assets.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.pdfdesk.service.assets.exception.UploadException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class UploadRateLimiterTest {
  private static final Instant START = Instant.parse("2026-12-20T10:00:00Z");

  private final UploadRateLimiter limiter = new UploadRateLimiter();

  @Test
  void allows60UploadsPerUserInAnyHour() {
    for (int i = 0; i < 60; i++) {
      limiter.acquire("me", START.plusSeconds(i));
    }

    UploadException refused =
        catchThrowableOfType(
            UploadException.class, () -> limiter.acquire("me", START.plusSeconds(3000)));
    assertThat(refused.getCode()).isEqualTo(305);
    assertThat(refused.getDetails()).containsEntry("retryAfterSeconds", 601L);

    assertThatCode(() -> limiter.acquire("someone-else", START.plusSeconds(3000)))
        .doesNotThrowAnyException();
    assertThatCode(() -> limiter.acquire("me", START.plusSeconds(3601))).doesNotThrowAnyException();
  }
}
