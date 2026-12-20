package com.pdfdesk.service.pages.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pdfdesk.service.pages.exception.PageException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PagePositionsTest {

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "a-0", "a 0", "đ"})
  void rejectsAMalformedPosition(String position) {
    assertThatThrownBy(() -> PagePositions.validate(position))
        .isInstanceOf(PageException.class)
        .extracting("code")
        .isEqualTo(206);
  }

  @Test
  void acceptsUpTo64Characters() {
    assertThatCode(() -> PagePositions.validate("a".repeat(64))).doesNotThrowAnyException();
    assertThatThrownBy(() -> PagePositions.validate("a".repeat(65)))
        .isInstanceOf(PageException.class);
  }

  /** Expected values come from the test suite of the fractional-indexing npm package. */
  @ParameterizedTest
  @CsvSource({
    "a0, , a1",
    "a1, , a2",
    "Zz, , a0",
    "Zz, a0, ZzV",
    "Zz, a1, a0",
    "a0, a1, a0V",
    "a1, a2, a1V",
    "a0V, a1, a0l",
    "a0, a0V, a0G",
    "a0, a0G, a08",
    "b125, b129, b127",
    "a0, a1V, a1",
    "az, , b00",
    "bzz, , c000",
  })
  void makesTheSameKeysAsTheViewer(String before, String after, String expected) {
    assertThat(PagePositions.between(before, after)).contains(expected);
  }

  @ParameterizedTest
  @CsvSource({"a1, a1", "a2, a1", "5, a1", "a0, a10", "b1, "})
  void hasNoKeyForAnEmptyGapOrAnUnknownFormat(String before, String after) {
    assertThat(PagePositions.between(before, after)).isEmpty();
  }

  @Test
  void sequenceIsOrderedAndShort() {
    List<String> keys = PagePositions.sequence(5000);

    assertThat(keys).startsWith("a0", "a1").isSorted().doesNotHaveDuplicates();
    assertThat(keys).allSatisfy(key -> assertThat(key).hasSizeLessThanOrEqualTo(4));
  }
}
