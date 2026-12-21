package com.pdfdesk.service.content.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** What each prop and style of BlockNote 0.58 may contain. A value that fails is dropped. */
final class PropRules {
  static final int MAX_STRING_LENGTH = 2_000;
  static final int MAX_LANGUAGE_LENGTH = 32;
  static final int MAX_HEADING_LEVEL = 3;
  static final int MAX_PIXELS = 100_000;

  /** The editor lays a table out cell by cell, so one huge span could freeze it. Same as HTML. */
  static final int MAX_TABLE_SPAN = 1_000;

  private static final Set<String> COLORS =
      Set.of(
          "default", "gray", "brown", "red", "orange", "yellow", "green", "blue", "purple", "pink");
  private static final Set<String> ALIGNMENTS = Set.of("left", "center", "right", "justify");

  static final Predicate<JsonNode> BOOLEAN = JsonNode::isBoolean;
  static final Predicate<JsonNode> INTEGER = v -> v.isIntegralNumber() && v.canConvertToInt();
  static final Predicate<JsonNode> COLOR = v -> v.isTextual() && COLORS.contains(v.textValue());
  static final Predicate<JsonNode> ALIGNMENT =
      v -> v.isTextual() && ALIGNMENTS.contains(v.textValue());
  static final Predicate<JsonNode> PIXELS =
      v -> v.isNumber() && v.doubleValue() > 0 && v.doubleValue() <= MAX_PIXELS;

  static final Map<String, Predicate<JsonNode>> TEXT_BLOCK =
      Map.of("backgroundColor", COLOR, "textColor", COLOR, "textAlignment", ALIGNMENT);

  static final Map<String, Predicate<JsonNode>> TABLE_CELL =
      with(
          TEXT_BLOCK,
          Map.of(
              "colspan", integer(1, MAX_TABLE_SPAN),
              "rowspan", integer(1, MAX_TABLE_SPAN)));

  static final Map<String, Predicate<JsonNode>> STYLES =
      Map.of(
          "bold", BOOLEAN,
          "italic", BOOLEAN,
          "underline", BOOLEAN,
          "strike", BOOLEAN,
          "code", BOOLEAN,
          "textColor", COLOR,
          "backgroundColor", COLOR);

  private PropRules() {}

  static Predicate<JsonNode> integer(int min, int max) {
    return v -> INTEGER.test(v) && v.intValue() >= min && v.intValue() <= max;
  }

  static Predicate<JsonNode> string(int maxLength) {
    return v -> v.isTextual() && v.textValue().length() <= maxLength;
  }

  static Map<String, Predicate<JsonNode>> with(
      Map<String, Predicate<JsonNode>> base, Map<String, Predicate<JsonNode>> more) {
    Map<String, Predicate<JsonNode>> all = new HashMap<>(base);
    all.putAll(more);
    return Map.copyOf(all);
  }
}
