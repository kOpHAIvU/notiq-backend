package com.pdfdesk.service.assets.service;

import static com.pdfdesk.service.assets.AssetFixtures.pending;
import static com.pdfdesk.service.assets.AssetFixtures.ready;
import static com.pdfdesk.service.assets.ImageFixtures.image;
import static com.pdfdesk.service.assets.ImageFixtures.jpegWithMetadata;
import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.SOMEONE_ELSE;
import static com.pdfdesk.service.pages.PageFixtures.page;
import static com.pdfdesk.service.pages.PageFixtures.trashed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.assets.dto.CreateImageUploadInput;
import com.pdfdesk.service.assets.dto.ImageUpload;
import com.pdfdesk.service.assets.model.Asset;
import com.pdfdesk.service.assets.model.AssetPurpose;
import com.pdfdesk.service.assets.model.AssetStatus;
import com.pdfdesk.service.assets.repository.AssetRepository;
import com.pdfdesk.service.assets.storage.ImageStorage;
import com.pdfdesk.service.assets.storage.PostForm;
import com.pdfdesk.service.assets.storage.StoredObject;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.service.PageGuard;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.AbstractThrowableAssert;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UploadServiceTest {
  private static final long LIMIT = 2_000_000;

  @Mock private AssetRepository assets;
  @Mock private ImageStorage storage;
  @Mock private PageRepository pages;
  @Captor private ArgumentCaptor<Asset> created;

  private UploadService service;

  @BeforeEach
  void setUp() {
    service =
        new UploadService(
            assets,
            storage,
            new PageGuard(pages),
            new UploadRateLimiter(),
            LIMIT,
            Duration.ofMinutes(5));
    lenient().when(pages.findById("p")).thenReturn(page("p", Page.ROOT));
    lenient()
        .when(storage.presignUpload(any(), any(), anyLong(), any()))
        .thenReturn(new PostForm("https://s3/", Map.of("key", "k")));
  }

  private static CreateImageUploadInput input(String pageId, String contentType, int size) {
    return new CreateImageUploadInput(pageId, AssetPurpose.BLOCK, "../a.png", contentType, size);
  }

  private static AbstractThrowableAssert<?, ?> assertFails(int code, ThrowingCallable call) {
    AbstractThrowableAssert<?, ?> failure = assertThatThrownBy(call);
    failure.extracting("code").isEqualTo(code);
    return failure;
  }

  /** A pending PNG upload of mine, with these bytes in S3. */
  private Asset uploaded(byte[] content) {
    Asset asset = pending("a", ME);
    asset.setSize((long) content.length);
    when(assets.findById("a")).thenReturn(asset);
    lenient()
        .when(storage.find("key-a"))
        .thenReturn(Optional.of(new StoredObject(content.length, asset.getContentType())));
    lenient()
        .when(storage.readStart(eq("key-a"), anyInt()))
        .thenAnswer(call -> Arrays.copyOf(content, Math.min(content.length, call.getArgument(1))));
    lenient().when(assets.completePending(asset)).thenReturn(true);
    return asset;
  }

  @Test
  void createStoresAPendingAssetAndSignsForExactlyThatFile() {
    ImageUpload upload = service.create(ME, input("p", "image/jpeg", 500));

    verify(assets).create(created.capture());
    Asset asset = created.getValue();
    assertThat(asset.getId()).isEqualTo(upload.uploadId());
    assertThat(asset.getStatus()).isEqualTo(AssetStatus.PENDING);
    assertThat(asset.getPendingSince()).isNotNull();
    assertThat(asset.getFileName()).isEqualTo("../a.png");
    assertThat(asset.getKey()).isEqualTo("u/me/p/p/" + asset.getId() + ".jpg");
    verify(storage).presignUpload(eq(asset.getKey()), eq("image/jpeg"), eq(500L), any());
    assertThat(upload.fields()).containsEntry("key", "k");
  }

  @Test
  void createNeedsAnActivePageOfTheCaller() {
    Page theirs = page("theirs", Page.ROOT);
    theirs.setOwnerId(SOMEONE_ELSE);
    lenient().when(pages.findById("theirs")).thenReturn(theirs);
    lenient().when(pages.findById("bin")).thenReturn(trashed(page("bin", Page.ROOT), "bin"));

    assertFails(201, () -> service.create(ME, input("theirs", "image/png", 1)));
    assertFails(201, () -> service.create(ME, input("missing", "image/png", 1)));
    assertFails(202, () -> service.create(ME, input("bin", "image/png", 1)));
    verifyNoInteractions(assets, storage);
  }

  @Test
  void createRefusesOtherTypesAndSizes() {
    for (String type : List.of("image/svg+xml", "image/heic", "text/html", "IMAGE/PNG", "")) {
      assertFails(301, () -> service.create(ME, input("p", type, 1)))
          .extracting("details")
          .isEqualTo(
              Map.of("allowed", List.of("image/png", "image/jpeg", "image/gif", "image/webp")));
    }
    assertFails(302, () -> service.create(ME, input("p", "image/png", (int) LIMIT + 1)))
        .extracting("details")
        .isEqualTo(Map.of("limitBytes", LIMIT));
    assertThatThrownBy(() -> service.create(ME, input("p", "image/png", 0)))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(assets, storage);
  }

  @Test
  void createIsRateLimited() {
    for (int i = 0; i < UploadRateLimiter.MAX_PER_WINDOW; i++) {
      service.create(ME, input("p", "image/png", 1));
    }

    assertFails(305, () -> service.create(ME, input("p", "image/png", 1)));
  }

  @Test
  void completeMeasuresTheImageAndTagsTheObjectBeforeTheRow() {
    uploaded(image("png", 30, 20));

    Asset asset = service.complete(ME, "a");

    assertThat(asset.getStatus()).isEqualTo(AssetStatus.READY);
    assertThat(asset.getPendingSince()).isNull();
    assertThat(asset.getWidth()).isEqualTo(30);
    assertThat(asset.getHeight()).isEqualTo(20);
    InOrder order = inOrder(storage, assets);
    order.verify(storage).markReady("key-a");
    order.verify(assets).completePending(asset);
  }

  @Test
  void completeFindsTheSizeOfAJpegBehindLongMetadata() {
    byte[] photo = jpegWithMetadata(30, 20, 3);
    uploaded(photo).setContentType("image/jpeg");
    when(storage.find("key-a"))
        .thenReturn(Optional.of(new StoredObject(photo.length, "image/jpeg")));

    assertThat(service.complete(ME, "a").getWidth()).isEqualTo(30);
  }

  @Test
  void completeAgainReturnsTheSameAsset() {
    Asset done = ready("a", ME);
    when(assets.findById("a")).thenReturn(done);

    assertThat(service.complete(ME, "a")).isSameAs(done);
    verifyNoInteractions(storage);
  }

  @Test
  void completeThatLosesARaceReturnsTheWinner() {
    Asset mine = uploaded(image("png", 30, 20));
    Asset winner = ready("a", ME);
    when(assets.findById("a")).thenReturn(mine, winner);
    when(assets.completePending(mine)).thenReturn(false);

    assertThat(service.complete(ME, "a")).isSameAs(winner);
    verify(storage, never()).delete(any());
  }

  @Test
  void completeAfterThePageWasDeletedLeavesNoObject() {
    Asset mine = uploaded(image("png", 30, 20));
    when(assets.findById("a")).thenReturn(mine, (Asset) null);
    when(assets.completePending(mine)).thenReturn(false);

    assertFails(303, () -> service.complete(ME, "a"));
    verify(storage).delete(List.of("key-a"));
  }

  @Test
  void completeHidesOtherPeoplesUploads() {
    when(assets.findById("theirs")).thenReturn(pending("theirs", SOMEONE_ELSE));

    for (String id : List.of("theirs", "missing", "")) {
      assertFails(303, () -> service.complete(ME, id));
    }
    verifyNoInteractions(storage);
  }

  @Test
  void completeBeforeTheUploadCanBeTriedAgain() {
    when(assets.findById("a")).thenReturn(pending("a", ME));
    when(storage.find("key-a")).thenReturn(Optional.empty());

    assertFails(304, () -> service.complete(ME, "a"));
    verify(storage, never()).delete(any());
  }

  private void assertRefusedAndDeleted() {
    assertFails(304, () -> service.complete(ME, "a"));
    verify(storage).delete(List.of("key-a"));
    verify(storage, never()).markReady(anyString());
    verify(assets, never()).completePending(any());
  }

  @Test
  void completeRefusesHtmlRenamedToPng() {
    uploaded("<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
    assertRefusedAndDeleted();
  }

  @Test
  void completeRefusesAnotherImageTypeThanDeclared() {
    uploaded(image("gif", 30, 20));
    assertRefusedAndDeleted();
  }

  @Test
  void completeRefusesImagesOver12000PixelsASide() {
    uploaded(image("png", 12_001, 1));
    assertRefusedAndDeleted();
  }

  @Test
  void completeRefusesABiggerObjectThanDeclared() {
    uploaded(image("png", 30, 20)).setSize(10L);
    assertRefusedAndDeleted();
  }

  @Test
  void completeRefusesAnotherStoredContentType() {
    uploaded(image("png", 30, 20));
    when(storage.find("key-a")).thenReturn(Optional.of(new StoredObject(10, "text/html")));
    assertRefusedAndDeleted();
  }
}
