package com.pdfdesk.service.pages.service;

import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import java.text.Normalizer;
import java.util.Locale;

final class PageTitles {
  static final int MAX_LENGTH = 200;
  private static final String COPY_SUFFIX = " (copy)";

  private PageTitles() {}

  /** One trimmed line; {@code ""} means Untitled. */
  static String clean(String title) {
    if (title == null) {
      return "";
    }
    String cleaned = title.replaceAll("\\R+", " ").strip();
    if (cleaned.length() > MAX_LENGTH) {
      throw new PageException(PageErrorCode.PAGE_TITLE_TOO_LONG);
    }
    return cleaned;
  }

  /** Lower-case without diacritics, so "tieu de" finds "Tiêu đề". */
  static String normalizeForSearch(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT)
        .replace('đ', 'd')
        .strip();
  }

  /** "&lt;title&gt; (copy)", shortening a long title so the result still fits. */
  static String copyOf(String title) {
    int end = Math.min(title.length(), MAX_LENGTH - COPY_SUFFIX.length());
    if (end < title.length() && Character.isHighSurrogate(title.charAt(end - 1))) {
      end--;
    }
    return (title.substring(0, end) + COPY_SUFFIX).strip();
  }
}
