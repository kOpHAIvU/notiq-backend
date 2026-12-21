package com.pdfdesk.service.assets.service;

import static com.pdfdesk.service.assets.AssetFixtures.pending;
import static com.pdfdesk.service.assets.AssetFixtures.ready;
import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.SOMEONE_ELSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.assets.dto.AssetUrl;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageStorage;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AssetUrlServiceTest {
  private static final Duration TTL = Duration.ofHours(1);

  @Mock private AssetRepository assets;
  @Mock private ImageStorage storage;

  private AssetUrlService service;

  @BeforeEach
  void setUp() {
    service = new AssetUrlService(assets, storage, TTL);
  }

  @Test
  void onlyTheCallersReadyAssetsGetAUrl() {
    when(assets.findByIds(Set.of("mine", "theirs", "unfinished")))
        .thenReturn(
            List.of(ready("mine", ME), ready("theirs", SOMEONE_ELSE), pending("unfinished", ME)));
    when(storage.presignGet("key-mine", "image/png", TTL)).thenReturn("https://signed");

    List<AssetUrl> urls = service.urls(ME, List.of("mine", "theirs", "unfinished", "mine", ""));

    assertThat(urls).extracting(AssetUrl::id).containsExactly("mine");
    assertThat(urls.get(0).url()).isEqualTo("https://signed");
  }

  @Test
  void noIdsNeedNoLookupAndMoreThan100AreRefused() {
    assertThat(service.urls(ME, List.of())).isEmpty();
    assertThatThrownBy(() -> service.urls(ME, Collections.nCopies(101, "a")))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(assets);
  }

  @Test
  void coversAndIconsNeedAReadyAssetOfTheCaller() {
    lenient().when(assets.findById("mine")).thenReturn(ready("mine", ME));
    lenient().when(assets.findById("theirs")).thenReturn(ready("theirs", SOMEONE_ELSE));
    lenient().when(assets.findById("unfinished")).thenReturn(pending("unfinished", ME));

    assertThat(service.requireReady(ME, "mine")).isEqualTo("mine");
    for (String id : List.of("theirs", "unfinished", "missing", "")) {
      assertThatThrownBy(() -> service.requireReady(ME, id))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}
