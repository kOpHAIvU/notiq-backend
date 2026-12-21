package com.pdfdesk.service.content.validation;

import static com.pdfdesk.service.content.validation.PropRules.ALIGNMENT;
import static com.pdfdesk.service.content.validation.PropRules.BOOLEAN;
import static com.pdfdesk.service.content.validation.PropRules.COLOR;
import static com.pdfdesk.service.content.validation.PropRules.INTEGER;
import static com.pdfdesk.service.content.validation.PropRules.MAX_HEADING_LEVEL;
import static com.pdfdesk.service.content.validation.PropRules.MAX_LANGUAGE_LENGTH;
import static com.pdfdesk.service.content.validation.PropRules.MAX_STRING_LENGTH;
import static com.pdfdesk.service.content.validation.PropRules.PIXELS;
import static com.pdfdesk.service.content.validation.PropRules.TEXT_BLOCK;
import static com.pdfdesk.service.content.validation.PropRules.integer;
import static com.pdfdesk.service.content.validation.PropRules.string;
import static com.pdfdesk.service.content.validation.PropRules.with;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The blocks the editor can render, with the props each one keeps. */
enum BlockType {
  PARAGRAPH("paragraph", Content.INLINE, TEXT_BLOCK),
  HEADING(
      "heading",
      Content.INLINE,
      with(TEXT_BLOCK, Map.of("level", integer(1, MAX_HEADING_LEVEL), "isToggleable", BOOLEAN))),
  BULLET_LIST_ITEM("bulletListItem", Content.INLINE, TEXT_BLOCK),
  NUMBERED_LIST_ITEM(
      "numberedListItem", Content.INLINE, with(TEXT_BLOCK, Map.of("start", INTEGER))),
  CHECK_LIST_ITEM("checkListItem", Content.INLINE, with(TEXT_BLOCK, Map.of("checked", BOOLEAN))),
  TOGGLE_LIST_ITEM("toggleListItem", Content.INLINE, TEXT_BLOCK),
  QUOTE("quote", Content.INLINE, Map.of("backgroundColor", COLOR, "textColor", COLOR)),
  CODE_BLOCK("codeBlock", Content.PLAIN, Map.of("language", string(MAX_LANGUAGE_LENGTH))),
  DIVIDER("divider", Content.NONE, Map.of()),
  CALLOUT("callout", Content.INLINE, TEXT_BLOCK),
  TABLE("table", Content.TABLE, Map.of("textColor", COLOR)),
  /** {@code url} isn't listed: an unsafe one is replaced by {@code ""}, not dropped. */
  IMAGE(
      "image",
      Content.NONE,
      Map.of(
          "caption", string(MAX_STRING_LENGTH),
          "name", string(MAX_STRING_LENGTH),
          "previewWidth", PIXELS,
          "textAlignment", ALIGNMENT,
          "backgroundColor", COLOR));

  enum Content {
    /** Styled text and links. */
    INLINE,
    /** Text without styles or links. */
    PLAIN,
    TABLE,
    NONE
  }

  private static final Map<String, BlockType> BY_NAME =
      Arrays.stream(values()).collect(Collectors.toMap(t -> t.jsonName, Function.identity()));

  private final String jsonName;
  final Content content;
  final Map<String, Predicate<JsonNode>> props;

  BlockType(String jsonName, Content content, Map<String, Predicate<JsonNode>> props) {
    this.jsonName = jsonName;
    this.content = content;
    this.props = props;
  }

  /** Null for a type the editor doesn't have. */
  static BlockType named(String jsonName) {
    return BY_NAME.get(jsonName);
  }
}
