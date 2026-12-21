package com.pdfdesk.service.assets.service;

import com.pdfdesk.service.assets.exception.UploadErrorCode;
import com.pdfdesk.service.assets.exception.UploadException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Uploads started per user in the last hour. Kept in memory, so each instance counts its own. */
@Component
public class UploadRateLimiter {
  static final int MAX_PER_WINDOW = 60;
  static final Duration WINDOW = Duration.ofHours(1);

  private final Map<String, Deque<Instant>> startedByUser = new ConcurrentHashMap<>();

  public void acquire(String userId, Instant now) {
    startedByUser.compute(
        userId,
        (id, existing) -> {
          Deque<Instant> started = existing == null ? new ArrayDeque<>() : existing;
          dropExpired(started, now);
          if (started.size() >= MAX_PER_WINDOW) {
            long wait = Duration.between(now, started.peekFirst().plus(WINDOW)).toSeconds() + 1;
            throw new UploadException(
                UploadErrorCode.UPLOAD_RATE_LIMITED, Map.of("retryAfterSeconds", wait));
          }
          started.addLast(now);
          return started;
        });
  }

  @Scheduled(fixedRateString = "PT1H")
  void forgetIdleUsers() {
    Instant now = Instant.now();
    for (String userId : startedByUser.keySet()) {
      startedByUser.computeIfPresent(
          userId,
          (id, started) -> {
            dropExpired(started, now);
            return started.isEmpty() ? null : started;
          });
    }
  }

  private static void dropExpired(Deque<Instant> started, Instant now) {
    Instant cutoff = now.minus(WINDOW);
    while (!started.isEmpty() && !started.peekFirst().isAfter(cutoff)) {
      started.removeFirst();
    }
  }
}
