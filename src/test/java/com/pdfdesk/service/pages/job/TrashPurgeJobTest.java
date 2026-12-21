package com.pdfdesk.service.pages.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.pdfdesk.service.pages.service.PageTreeService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TrashPurgeJobTest {

  @Test
  void purgesWhatWasTrashedLongerAgoThanTheRetention() {
    PageTreeService service = mock(PageTreeService.class);

    new TrashPurgeJob(service, Duration.ofDays(30)).purge();

    ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
    verify(service).purgeTrashedBefore(cutoff.capture());
    assertThat(cutoff.getValue())
        .isCloseTo(Instant.now().minus(30, ChronoUnit.DAYS), within(1, ChronoUnit.MINUTES));
  }
}
