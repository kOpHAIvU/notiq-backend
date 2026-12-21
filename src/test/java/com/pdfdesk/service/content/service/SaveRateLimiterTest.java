package com.pdfdesk.service.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.pdfdesk.service.content.exception.ContentException;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SaveRateLimiterTest {
  private static final Instant START = Instant.parse("2026-12-20T10:00:00Z");

  private final SaveRateLimiter limiter = new SaveRateLimiter();

  @BeforeEach
  void useUpTheBurst() {
    for (int i = 0; i < 4; i++) {
      limiter.acquire("me", "page", START);
    }
  }

  private ContentException refusedAt(Instant now) {
    return catchThrowableOfType(ContentException.class, () -> limiter.acquire("me", "page", now));
  }

  @Test
  void theFifthSaveIsRefused() {
    assertThat(refusedAt(START.plusMillis(249)).getCode()).isEqualTo(213);
  }

  @Test
  void oneMoreSaveIsAllowedEveryQuarterSecond() {
    limiter.acquire("me", "page", START.plusMillis(250));

    assertThat(refusedAt(START.plusMillis(251))).isNotNull();
  }

  @Test
  void otherPagesAndUsersHaveTheirOwnLimit() {
    assertThatCode(() -> limiter.acquire("me", "other-page", START)).doesNotThrowAnyException();
    assertThatCode(() -> limiter.acquire("someone-else", "page", START)).doesNotThrowAnyException();
  }

  @Test
  void aPageIsForgottenOnceItsBucketIsFull() {
    limiter.forgetFullBuckets(START.plusMillis(999));
    assertThat(limiter.size()).isEqualTo(1);

    limiter.forgetFullBuckets(START.plusMillis(1000));
    assertThat(limiter.size()).isZero();
  }
}
