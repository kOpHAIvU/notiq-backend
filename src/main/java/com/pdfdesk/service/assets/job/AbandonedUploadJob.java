package com.pdfdesk.service.assets.job;

import com.pdfdesk.service.assets.service.AssetCleanupService;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs with the trash purge. The bucket's lifecycle rule deletes most of the objects itself. */
@Component
@RequiredArgsConstructor
public class AbandonedUploadJob {
  private static final Duration MAX_AGE = Duration.ofDays(1);

  private final AssetCleanupService assetCleanupService;

  @Scheduled(cron = "${pages.trash.purge-cron:0 30 3 * * *}")
  public void purge() {
    assetCleanupService.deletePendingBefore(Instant.now().minus(MAX_AGE));
  }
}
