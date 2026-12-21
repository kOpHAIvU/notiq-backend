package com.pdfdesk.service.assets.service;

import static com.pdfdesk.service.assets.AssetFixtures.pending;
import static com.pdfdesk.service.assets.AssetFixtures.ready;
import static com.pdfdesk.service.pages.PageFixtures.ME;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageStorage;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AssetCleanupServiceTest {
  @Mock private AssetRepository assets;
  @Mock private ImageStorage storage;

  private AssetCleanupService service;

  @BeforeEach
  void setUp() {
    service = new AssetCleanupService(assets, storage);
  }

  @Test
  void deletesEveryObjectAndRowOfThePage() {
    when(assets.findByPage("p")).thenReturn(List.of(ready("a", ME), pending("b", ME)));

    service.deleteForPage("p", null);

    verify(storage).delete(List.of("key-a", "key-b"));
    verify(assets).delete("a");
    verify(assets).delete("b");
  }

  @Test
  void aPageWithoutImagesNeedsNoStorage() {
    when(assets.findByPage("p")).thenReturn(List.of());

    service.deleteForPage("p", null);

    verifyNoInteractions(storage);
  }

  @Test
  void keepsTheRowsWhenTheObjectsCouldNotBeDeleted() {
    when(assets.findByPage("p")).thenReturn(List.of(ready("a", ME)));
    doThrow(new IllegalStateException("S3 is down")).when(storage).delete(any());

    assertThatThrownBy(() -> service.deleteForPage("p", null)).hasMessage("S3 is down");
    verify(assets, never()).delete(any());
  }

  @Test
  void keepsImagesThatACopyOfThePageShows() {
    Asset shared = ready("shared", ME);
    Asset later = ready("later", ME);
    later.setCreatedAt("2026-12-03T00:00:00Z");
    when(assets.findByPage("p")).thenReturn(List.of(shared, later));

    service.deleteForPage("p", "2026-12-02T00:00:00.5Z");

    verify(storage).delete(List.of("key-later"));
    verify(assets, never()).delete("shared");
  }

  @Test
  void abandonedUploadsGoUnlessCompletedMeanwhileAndOneFailureDoesNotStopTheRest() {
    when(assets.findPendingBefore("2026-12-02T00:00:00Z"))
        .thenReturn(List.of(pending("completed", ME), pending("broken", ME), pending("old", ME)));
    when(assets.deletePending("completed")).thenReturn(false);
    when(assets.deletePending("broken")).thenThrow(new IllegalStateException("boom"));
    when(assets.deletePending("old")).thenReturn(true);

    service.deletePendingBefore(Instant.parse("2026-12-02T00:00:00Z"));

    verify(storage).delete(List.of("key-old"));
    verify(storage, never()).delete(List.of("key-completed"));
  }
}
