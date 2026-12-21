package com.pdfdesk.service.content.service;

import com.pdfdesk.service.content.exception.ContentErrorCode;
import com.pdfdesk.service.content.exception.ContentException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** A token bucket per user and page. Kept in memory, so each instance counts its own. */
@Component
public class SaveRateLimiter {
  static final int SAVES_PER_SECOND = 4;

  private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

  public void acquire(String userId, String pageId, Instant now) {
    buckets.compute(
        userId + "#" + pageId,
        (key, existing) -> {
          double tokens = existing == null ? SAVES_PER_SECOND : existing.tokensAt(now);
          if (tokens < 1) {
            throw new ContentException(ContentErrorCode.SAVE_RATE_LIMITED);
          }
          return new Bucket(tokens - 1, now);
        });
  }

  @Scheduled(fixedRateString = "PT1M")
  void forgetIdlePages() {
    forgetFullBuckets(Instant.now());
  }

  /** A full bucket is the same as none. */
  void forgetFullBuckets(Instant now) {
    buckets.values().removeIf(bucket -> bucket.tokensAt(now) >= SAVES_PER_SECOND);
  }

  int size() {
    return buckets.size();
  }

  private record Bucket(double tokens, Instant updatedAt) {
    double tokensAt(Instant now) {
      double seconds = Math.max(0, Duration.between(updatedAt, now).toMillis()) / 1000.0;
      return Math.min(SAVES_PER_SECOND, tokens + seconds * SAVES_PER_SECOND);
    }
  }
}
