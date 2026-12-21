package com.pdfdesk.service.content.service;

import static com.pdfdesk.service.pages.PageFixtures.ME;
import static com.pdfdesk.service.pages.PageFixtures.SOMEONE_ELSE;
import static com.pdfdesk.service.pages.PageFixtures.page;
import static com.pdfdesk.service.pages.PageFixtures.trashed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pdfdesk.service.content.dto.PageDocument;
import com.pdfdesk.service.content.dto.SaveResult;
import com.pdfdesk.service.content.exception.ContentException;
import com.pdfdesk.service.content.model.Gzip;
import com.pdfdesk.service.content.model.PageContent;
import com.pdfdesk.service.content.repository.PageContentRepository;
import com.pdfdesk.service.content.validation.DocumentValidator;
import com.pdfdesk.service.pages.exception.PageException;
import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.repository.ContentSave;
import com.pdfdesk.service.pages.repository.PageRepository;
import com.pdfdesk.service.pages.service.PageGuard;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.SdkBytes;

@ExtendWith(MockitoExtension.class)
class PageContentServiceTest {
  private static final String ID = "7d444840-9dc0-11d1-b245-5ffdce74fad2";
  private static final String VIETNAMESE = "Tiếng Việt: Đường phố Hà Nội 🌧️";
  private static final ContentSave SAVED = new ContentSave(ContentSave.Status.SAVED, null);
  private static final ContentSave STALE = new ContentSave(ContentSave.Status.STALE_VERSION, 9);
  private static final ContentSave PAGE_REFUSED =
      new ContentSave(ContentSave.Status.PAGE_REFUSED, null);

  @Mock private PageContentRepository contentRepository;
  @Mock private PageRepository pageRepository;

  private PageContentService service;

  @BeforeEach
  void setUp() {
    service = withCap(358_400);
  }

  private PageContentService withCap(int maxCompressedBytes) {
    return new PageContentService(
        contentRepository,
        pageRepository,
        new PageGuard(pageRepository),
        new DocumentValidator(),
        new SaveRateLimiter(),
        maxCompressedBytes);
  }

  private static List<Object> paragraph(String text) {
    Object inline = Map.of("type", "text", "text", text, "styles", Map.of("bold", true));
    return List.of(
        Map.of(
            "id", "b1",
            "type", "paragraph",
            "props", Map.of("textColor", "default"),
            "content", List.of(inline),
            "children", List.of()));
  }

  private static Map<String, Object> image(Map<String, Object> props) {
    return Map.of("id", "b1", "type", "image", "props", props, "children", List.of());
  }

  private void repositoryAnswers(ContentSave save) {
    when(pageRepository.saveContent(any(), anyInt())).thenReturn(save);
  }

  private PageContent stored() {
    ArgumentCaptor<PageContent> content = ArgumentCaptor.forClass(PageContent.class);
    verify(pageRepository).saveContent(content.capture(), anyInt());
    return content.getValue();
  }

  private ContentException contentError(int expectedVersion, Object blocks) {
    return catchThrowableOfType(
        ContentException.class, () -> service.save(ME, ID, expectedVersion, blocks));
  }

  private int pageError(String id) {
    return catchThrowableOfType(PageException.class, () -> service.save(ME, id, 3, paragraph("a")))
        .getCode();
  }

  @Test
  void aSaveStoresTheNextVersion() {
    repositoryAnswers(SAVED);

    SaveResult result = service.save(ME, ID, 7, paragraph("a"));

    PageContent content = stored();
    verify(pageRepository).saveContent(any(), eq(7));
    assertThat(content.getVersion()).isEqualTo(8);
    assertThat(content.getPageId()).isEqualTo(ID);
    assertThat(content.getOwnerId()).isEqualTo(ME);
    assertThat(result).isEqualTo(new SaveResult(8, content.getUpdatedAt(), 0));
  }

  @Test
  void aSavedDocumentReadsBackTheSame() throws Exception {
    repositoryAnswers(SAVED);
    service.save(ME, ID, 0, paragraph(VIETNAMESE));
    PageContent content = stored();
    when(contentRepository.findByPageId(ID)).thenReturn(content);

    assertThat(service.read(page(ID, Page.ROOT)))
        .isEqualTo(new PageDocument(1, paragraph(VIETNAMESE), content.getUpdatedAt(), false));
    assertThat(Gzip.decompress(content.getBlocks().asByteArray(), 10_000))
        .hasSize(content.getSizeBytes());
  }

  @Test
  void halfAnEmojiDoesNotFailTheSave() {
    repositoryAnswers(SAVED);
    service.save(ME, ID, 0, paragraph("a\ud83d"));
    PageContent content = stored();
    when(contentRepository.findByPageId(ID)).thenReturn(content);

    assertThat(service.read(page(ID, Page.ROOT)).blocks()).isEqualTo(paragraph("a?"));
  }

  @Test
  void theSanitisedDocumentIsStoredAndTheRemovedValuesCounted() throws Exception {
    repositoryAnswers(SAVED);
    Object unsafe = image(Map.of("url", "javascript:alert(1)", "onclick", "x"));

    assertThat(service.save(ME, ID, 0, List.of(unsafe)).removedValues()).isEqualTo(2);

    byte[] json = Gzip.decompress(stored().getBlocks().asByteArray(), 1000);
    assertThat(new String(json, StandardCharsets.UTF_8)).doesNotContain("javascript", "onclick");
  }

  @Test
  void anInvalidDocumentIsNotStored() {
    assertThat(contentError(0, Map.of("not", "a list")).getCode()).isEqualTo(221);
    verifyNoInteractions(pageRepository);
  }

  @Test
  void aDocumentAtTheCompressedLimitIsStoredAndOneByteOverIsNot() {
    repositoryAnswers(SAVED);
    // One instance, because Map.of may order its keys differently each time it is iterated.
    List<Object> blocks = paragraph(VIETNAMESE);
    service.save(ME, ID, 0, blocks);
    int size = stored().getBlocks().asByteArray().length;

    withCap(size).save(ME, ID, 0, blocks);
    service = withCap(size - 1);
    ContentException refused = contentError(0, blocks);

    assertThat(refused.getCode()).isEqualTo(212);
    assertThat(refused.getDetails()).containsEntry("limitBytes", size - 1);
    verify(pageRepository, times(2)).saveContent(any(), anyInt());
  }

  /** It compresses well enough to be stored, but could never be read back. */
  @Test
  void aDocumentOverTheUncompressedLimitIsNotStored() {
    ContentException refused =
        contentError(0, Collections.nCopies(6000, image(Map.of("caption", "a".repeat(2000)))));

    assertThat(refused.getCode()).isEqualTo(212);
    assertThat(refused.getDetails()).containsEntry("limitBytes", 10 * 1024 * 1024);
    verifyNoInteractions(pageRepository);
  }

  @Test
  void aStaleVersionIsAConflictWithTheStoredVersion() {
    repositoryAnswers(STALE);
    when(pageRepository.findById(ID)).thenReturn(page(ID, Page.ROOT));

    ContentException refused = contentError(3, paragraph("a"));

    assertThat(refused.getCode()).isEqualTo(211);
    assertThat(refused.getDetails()).isEqualTo(Map.of("currentVersion", 9));
  }

  /** The viewer recognises its own save by {@code currentVersion}. */
  @Test
  void aRetryAfterALostResponseConflictsWithItsOwnVersion() {
    when(pageRepository.saveContent(any(), eq(3)))
        .thenReturn(SAVED)
        .thenReturn(new ContentSave(ContentSave.Status.STALE_VERSION, 4));
    when(pageRepository.findById(ID)).thenReturn(page(ID, Page.ROOT));

    SaveResult lost = service.save(ME, ID, 3, paragraph("a"));

    assertThat(contentError(3, paragraph("a")).getDetails())
        .containsEntry("currentVersion", lost.version());
  }

  @Test
  void aTrashedPageIsReportedBeforeAStaleVersion() {
    repositoryAnswers(STALE);
    when(pageRepository.findById(ID)).thenReturn(trashed(page(ID, Page.ROOT), ID));

    assertThat(pageError(ID)).isEqualTo(202);
  }

  @Test
  void aMissingPageIsNotFound() {
    repositoryAnswers(PAGE_REFUSED);

    assertThat(pageError(ID)).isEqualTo(201);
  }

  @Test
  void someoneElsesPageIsNotFound() {
    repositoryAnswers(PAGE_REFUSED);
    Page theirs = page(ID, Page.ROOT);
    theirs.setOwnerId(SOMEONE_ELSE);
    when(pageRepository.findById(ID)).thenReturn(theirs);

    assertThat(pageError(ID)).isEqualTo(201);
  }

  @Test
  void aPageRestoredRightAfterTheRefusalWasInTrash() {
    repositoryAnswers(PAGE_REFUSED);
    when(pageRepository.findById(ID)).thenReturn(page(ID, Page.ROOT));

    assertThat(pageError(ID)).isEqualTo(202);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "p1", "7d444840-9dc0-11d1-b245-5ffdce74fad2x"})
  void anIdThatIsNoPageIdIsNotFound(String id) {
    assertThat(pageError(id)).isEqualTo(201);
    verifyNoInteractions(pageRepository);
  }

  @Test
  void tooManySavesAtOnceAreRefused() {
    repositoryAnswers(SAVED);

    ContentException refused =
        catchThrowableOfType(
            ContentException.class,
            () -> {
              for (int i = 0; i < 1000; i++) {
                service.save(ME, ID, i, List.of());
              }
            });

    assertThat(refused.getCode()).isEqualTo(213);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"not\":\"a list\"}", "null", "[{", ""})
  void aBrokenStoredDocumentReadsAsEmptyAndUnreadable(String json) {
    byte[] gzipped = Gzip.compress(json.getBytes(StandardCharsets.UTF_8));
    when(contentRepository.findByPageId(ID))
        .thenReturn(PageContent.of(ID, ME, 5, gzipped, 1, "now"));

    assertThat(service.read(page(ID, Page.ROOT)))
        .isEqualTo(new PageDocument(5, List.of(), "now", true));
  }

  @Test
  void storedBytesThatAreMissingTooBigOrNotGzipReadAsUnreadable() {
    PageContent content = PageContent.empty(ID, ME, "now");
    when(contentRepository.findByPageId(ID)).thenReturn(content);

    content.setBlocks(SdkBytes.fromUtf8String("[]"));
    assertThat(service.read(page(ID, Page.ROOT)).unreadable()).isTrue();
    content.setBlocks(SdkBytes.fromByteArray(Gzip.compress(new byte[10 * 1024 * 1024 + 1])));
    assertThat(service.read(page(ID, Page.ROOT)).unreadable()).isTrue();
    content.setBlocks(null);
    assertThat(service.read(page(ID, Page.ROOT)).unreadable()).isTrue();
  }

  @Test
  void contentOfAnotherOwnerIsNotFound() {
    when(contentRepository.findByPageId(ID)).thenReturn(PageContent.empty(ID, SOMEONE_ELSE, "now"));

    PageException refused =
        catchThrowableOfType(PageException.class, () -> service.read(page(ID, Page.ROOT)));

    assertThat(refused.getCode()).isEqualTo(201);
  }
}
