package com.pdfdesk.service.pages.job;

import com.pdfdesk.service.pages.service.PageTreeService;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes pages that have been in Trash longer than the retention. Safe to run twice at once. */
@Component
public class TrashPurgeJob {
  private final PageTreeService pageTreeService;
  private final Duration retention;

  public TrashPurgeJob(
      PageTreeService pageTreeService, @Value("${pages.trash.retention:30d}") Duration retention) {
    this.pageTreeService = pageTreeService;
    this.retention = retention;
  }

  @Scheduled(cron = "${pages.trash.purge-cron:0 30 3 * * *}")
  public void purge() {
    pageTreeService.purgeTrashedBefore(Instant.now().minus(retention));
  }
}
