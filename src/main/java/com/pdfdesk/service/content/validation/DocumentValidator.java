package com.pdfdesk.service.content.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.pdfdesk.service.content.exception.ContentErrorCode;
import com.pdfdesk.service.content.exception.ContentException;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * Checks a BlockNote {@code Block[]} from a client and returns a copy that is safe to store. Broken
 * structure is refused; unsafe or unknown values are left out and counted.
 */
@Component
public class DocumentValidator {
  /** Top-level blocks are level 0, so this many levels of {@code children} fit below them. */
  static final int MAX_DEPTH = 20;

  static final int MAX_BLOCKS = 10_000;

  /** In UTF-16 units, like {@code length} in the editor. */
  static final int MAX_TEXT_LENGTH = 1_000_000;

  static final int MAX_ID_LENGTH = 64;

  /** An unknown type is echoed in the error, so a huge one is cut. */
  static final int MAX_REPORTED_TYPE_LENGTH = 64;

  public ValidatedDocument validate(JsonNode document) {
    Walk walk = new Walk();
    ArrayNode blocks = walk.blocks(array(document), 0);
    return new ValidatedDocument(blocks, walk.removed);
  }

  /** One pass over one document. */
  private static final class Walk {
    private int blockCount;
    private int textLength;
    private int removed;

    /** Recursive, but never deeper than MAX_DEPTH: the level is checked before going into it. */
    ArrayNode blocks(ArrayNode blocks, int depth) {
      if (depth > MAX_DEPTH && !blocks.isEmpty()) {
        throw new ContentException(ContentErrorCode.DOCUMENT_TOO_DEEP);
      }
      ArrayNode kept = newArray();
      for (JsonNode block : blocks) {
        kept.add(block(object(block), depth));
      }
      return kept;
    }

    private ObjectNode block(ObjectNode block, int depth) {
      if (++blockCount > MAX_BLOCKS) {
        throw new ContentException(ContentErrorCode.DOCUMENT_TOO_LARGE);
      }
      BlockType type = blockType(block.get("type"));
      if (string(block.get("id")).length() > MAX_ID_LENGTH) {
        throw invalid();
      }
      object(block.get("props"));
      array(block.get("children"));
      if (type.content != BlockType.Content.NONE && !block.has("content")) {
        throw invalid();
      }
      return rebuild(
          block,
          (key, value) ->
              switch (key) {
                case "id", "type" -> value;
                case "props" -> props(object(value), type);
                case "content" -> content(value, type);
                case "children" -> blocks(array(value), depth + 1);
                default -> null;
              });
    }

    private ObjectNode props(ObjectNode props, BlockType type) {
      return rebuild(
          props,
          (key, value) ->
              type == BlockType.IMAGE && key.equals("url")
                  ? imageUrl(value)
                  : allowed(type.props, key, value));
    }

    /** An empty url is an image block that has no image yet. */
    private JsonNode imageUrl(JsonNode url) {
      if (url.isTextual()
          && (url.textValue().isEmpty() || DocumentUrls.isSafeImage(url.textValue()))) {
        return url;
      }
      removed++;
      return TextNode.valueOf("");
    }

    private JsonNode content(JsonNode content, BlockType type) {
      return switch (type.content) {
        case INLINE -> inline(array(content), false);
        case PLAIN -> inline(array(content), true);
        case TABLE -> table(object(content));
        case NONE -> {
          if (!array(content).isEmpty()) {
            throw invalid();
          }
          yield content;
        }
      };
    }

    private ArrayNode inline(ArrayNode content, boolean plain) {
      ArrayNode kept = newArray();
      for (JsonNode node : content) {
        ObjectNode item = object(node);
        if (!string(item.get("type")).equals("link")) {
          kept.add(text(item, plain));
          continue;
        }
        ArrayNode linkText = newArray();
        for (JsonNode part : array(item.get("content"))) {
          linkText.add(text(object(part), plain));
        }
        JsonNode href = item.get("href");
        if (plain || href == null || !DocumentUrls.isSafeLink(href.asText())) {
          removed++;
          kept.addAll(linkText);
          continue;
        }
        kept.add(
            rebuild(
                item,
                (key, value) ->
                    switch (key) {
                      case "type", "href" -> value;
                      case "content" -> linkText;
                      default -> null;
                    }));
      }
      return kept;
    }

    private ObjectNode text(ObjectNode item, boolean plain) {
      requireType(item, "text");
      textLength += string(item.get("text")).length();
      if (textLength > MAX_TEXT_LENGTH) {
        throw new ContentException(ContentErrorCode.DOCUMENT_TOO_LARGE);
      }
      Map<String, Predicate<JsonNode>> styles = plain ? Map.of() : PropRules.STYLES;
      object(item.get("styles"));
      return rebuild(
          item,
          (key, value) ->
              switch (key) {
                case "type", "text" -> value;
                case "styles" -> rebuild(object(value), (k, v) -> allowed(styles, k, v));
                default -> null;
              });
    }

    private ObjectNode table(ObjectNode table) {
      requireType(table, "tableContent");
      array(table.get("rows"));
      return rebuild(
          table,
          (key, value) ->
              switch (key) {
                case "type" -> value;
                case "columnWidths" -> value.isArray() ? columnWidths(value) : null;
                case "headerRows", "headerCols" ->
                    PropRules.integer(0, PropRules.MAX_TABLE_SPAN).test(value) ? value : null;
                case "rows" -> rows(array(value));
                default -> null;
              });
    }

    /** Null is a column without a set width, so an invalid width becomes null. */
    private ArrayNode columnWidths(JsonNode widths) {
      ArrayNode kept = newArray();
      for (JsonNode width : widths) {
        if (width.isNull() || PropRules.PIXELS.test(width)) {
          kept.add(width);
        } else {
          removed++;
          kept.addNull();
        }
      }
      return kept;
    }

    private ArrayNode rows(ArrayNode rows) {
      ArrayNode kept = newArray();
      for (JsonNode row : rows) {
        array(object(row).get("cells"));
        kept.add(
            rebuild(object(row), (key, value) -> key.equals("cells") ? cells(array(value)) : null));
      }
      return kept;
    }

    private ArrayNode cells(ArrayNode cells) {
      ArrayNode kept = newArray();
      for (JsonNode cell : cells) {
        kept.add(cell instanceof ArrayNode content ? inline(content, false) : cell(object(cell)));
      }
      return kept;
    }

    private ObjectNode cell(ObjectNode cell) {
      requireType(cell, "tableCell");
      array(cell.get("content"));
      object(cell.get("props"));
      return rebuild(
          cell,
          (key, value) ->
              switch (key) {
                case "type" -> value;
                case "content" -> inline(array(value), false);
                case "props" ->
                    rebuild(object(value), (k, v) -> allowed(PropRules.TABLE_CELL, k, v));
                default -> null;
              });
    }

    /** A copy in the same key order; a key whose rule gives null is left out and counted. */
    private ObjectNode rebuild(ObjectNode source, BiFunction<String, JsonNode, JsonNode> rule) {
      ObjectNode kept = JsonNodeFactory.instance.objectNode();
      for (Map.Entry<String, JsonNode> field : source.properties()) {
        JsonNode value = rule.apply(field.getKey(), field.getValue());
        if (value == null) {
          removed++;
        } else {
          kept.set(field.getKey(), value);
        }
      }
      return kept;
    }
  }

  private static JsonNode allowed(
      Map<String, Predicate<JsonNode>> rules, String key, JsonNode value) {
    Predicate<JsonNode> rule = rules.get(key);
    return rule != null && rule.test(value) ? value : null;
  }

  private static BlockType blockType(JsonNode type) {
    String name = string(type);
    BlockType known = BlockType.named(name);
    if (known == null) {
      String reported = name.substring(0, Math.min(name.length(), MAX_REPORTED_TYPE_LENGTH));
      throw new ContentException(ContentErrorCode.INVALID_DOCUMENT, Map.of("blockType", reported));
    }
    return known;
  }

  private static void requireType(ObjectNode node, String type) {
    if (!string(node.get("type")).equals(type)) {
      throw invalid();
    }
  }

  private static ObjectNode object(JsonNode node) {
    if (node instanceof ObjectNode object) {
      return object;
    }
    throw invalid();
  }

  private static ArrayNode array(JsonNode node) {
    if (node instanceof ArrayNode array) {
      return array;
    }
    throw invalid();
  }

  private static String string(JsonNode node) {
    if (node != null && node.isTextual()) {
      return node.textValue();
    }
    throw invalid();
  }

  private static ArrayNode newArray() {
    return JsonNodeFactory.instance.arrayNode();
  }

  private static ContentException invalid() {
    return new ContentException(ContentErrorCode.INVALID_DOCUMENT);
  }
}
