package com.pdfdesk.service.pages.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pdfdesk.service.pages.exception.PageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PageTitlesTest {

  @ParameterizedTest
  @CsvSource({"Tiêu đề, tieu de", "ĐƯỜNG Đi, duong di", "Café, cafe", "' Plan ', plan"})
  void searchTextHasNoCaseOrDiacritics(String title, String expected) {
    assertThat(PageTitles.normalizeForSearch(title)).isEqualTo(expected);
  }

  @Test
  void cleanTrimsAndKeepsOneLine() {
    assertThat(PageTitles.clean("  One\r\ntwo\n ")).isEqualTo("One two");
    assertThat(PageTitles.clean(null)).isEmpty();
  }

  @Test
  void cleanRejectsMoreThan200Characters() {
    assertThat(PageTitles.clean(" " + "x".repeat(200) + " ")).hasSize(200);
    assertThatThrownBy(() -> PageTitles.clean("x".repeat(201)))
        .isInstanceOf(PageException.class)
        .extracting("code")
        .isEqualTo(204);
  }

  @Test
  void copyOfALongTitleStillFits() {
    assertThat(PageTitles.copyOf("Plan")).isEqualTo("Plan (copy)");
    assertThat(PageTitles.copyOf("x".repeat(200))).hasSize(200).endsWith("x (copy)");
    assertThat(PageTitles.copyOf("x".repeat(192) + "😀" + "x".repeat(6)))
        .isEqualTo("x".repeat(192) + " (copy)");
  }
}
