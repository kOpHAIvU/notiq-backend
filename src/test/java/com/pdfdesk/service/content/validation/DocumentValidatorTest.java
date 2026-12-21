package com.pdfdesk.service.content.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pdfdesk.service.content.exception.ContentException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * JSON in this class is written with single quotes; {@link #json} turns them into double quotes.
 */
class DocumentValidatorTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String HELLO = "[{'type':'text','text':'hi','styles':{}}]";
  private static final String TABLE =
      "{'type':'tableContent','columnWidths':[null],'rows':[{'cells':[[]]}]}";

  private final DocumentValidator validator = new DocumentValidator();

  // Blocks and props

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          paragraph        | {}
          paragraph        | {'backgroundColor':'default','textColor':'pink','textAlignment':'justify'}
          heading          | {'level':1}
          heading          | {'level':3,'isToggleable':true,'textColor':'red'}
          bulletListItem   | {'textAlignment':'right'}
          numberedListItem | {'start':5,'backgroundColor':'gray'}
          checkListItem    | {'checked':true,'textAlignment':'center'}
          toggleListItem   | {'textColor':'brown'}
          quote            | {'backgroundColor':'orange','textColor':'purple'}
          codeBlock        | {'language':'typescript'}
          divider          | {}
          callout          | {'backgroundColor':'blue'}
          table            | {'textColor':'green'}
          image            | {'url':'','caption':'','name':'','textAlignment':'left'}
          image            | {'url':'https://a.vn/b.png','previewWidth':512.5,'backgroundColor':'yellow'}
          """)
  void validPropsOfEveryBlockTypeAreKept(String type, String props) {
    assertUnchanged(document(blockWithProps(type, props)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          paragraph        | {'backgroundColor':'#ff0000'}
          paragraph        | {'textColor':'url(https://evil)'}
          paragraph        | {'textAlignment':'middle'}
          paragraph        | {'textColor':null}
          paragraph        | {'onclick':'alert(1)'}
          paragraph        | {'level':1}
          heading          | {'level':0}
          heading          | {'level':4}
          heading          | {'level':'2'}
          heading          | {'level':1.5}
          heading          | {'isToggleable':'yes'}
          bulletListItem   | {'checked':true}
          numberedListItem | {'start':'3'}
          numberedListItem | {'start':99999999999}
          checkListItem    | {'checked':'true'}
          toggleListItem   | {'textColor':7}
          quote            | {'textAlignment':'left'}
          codeBlock        | {'language':3}
          codeBlock        | {'textColor':'red'}
          divider          | {'textColor':'red'}
          callout          | {'icon':'<svg>'}
          table            | {'backgroundColor':'red'}
          image            | {'caption':{}}
          image            | {'name':1}
          image            | {'previewWidth':'512'}
          image            | {'previewWidth':0}
          image            | {'previewWidth':100001}
          image            | {'textAlignment':'top'}
          image            | {'textColor':'red'}
          """)
  void anInvalidOrUnknownPropIsDropped(String type, String props) {
    ValidatedDocument result = validator.validate(document(blockWithProps(type, props)));

    assertThat(result.blocks().get(0).get("props")).isEqualTo(json("{}"));
    assertThat(result.removedValues()).isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource({"codeBlock,language,32", "image,caption,2000", "image,name,2000"})
  void stringPropsAreKeptUpToTheirLimit(String type, String prop, int limit) {
    assertUnchanged(document(blockWithProp(type, prop, "é".repeat(limit))));

    ValidatedDocument result =
        validator.validate(document(blockWithProp(type, prop, "é".repeat(limit + 1))));
    assertThat(result.blocks().get(0).get("props").has(prop)).isFalse();
    assertThat(result.removedValues()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"video", "Paragraph", "", "script"})
  void anUnknownBlockTypeIsRefusedAndNamed(String type) {
    ObjectNode parent = paragraph();
    ((ArrayNode) parent.get("children")).add(paragraph().put("type", type));

    ContentException error = refuse(document(parent));

    assertThat(error.getCode()).isEqualTo(221);
    assertThat(error.getDetails()).isEqualTo(Map.of("blockType", type));
  }

  @Test
  void aVeryLongUnknownTypeIsCutInTheError() {
    ContentException error = refuse(document(paragraph().put("type", "x".repeat(5_000))));

    assertThat(error.getDetails()).isEqualTo(Map.of("blockType", "x".repeat(64)));
  }

  // Structure

  @ParameterizedTest
  @ValueSource(strings = {"{}", "null", "'text'", "1", "[1]", "[null]", "[[]]", "[{}]"})
  void aDocumentThatIsNotAnArrayOfBlocksIsRefused(String document) {
    assertThat(refuse(json(document)).getCode()).isEqualTo(221);
  }

  @Test
  void aMissingDocumentIsRefused() {
    assertThat(refuse(null).getCode()).isEqualTo(221);
  }

  @ParameterizedTest
  @ValueSource(strings = {"id", "type", "props", "content", "children"})
  void everyBlockKeyIsRequiredAndNeedsTheRightKindOfValue(String key) {
    ObjectNode missing = paragraph();
    missing.remove(key);
    assertThat(refuse(document(missing)).getCode()).isEqualTo(221);

    ObjectNode wrong = paragraph();
    wrong.put(key, 5);
    assertThat(refuse(document(wrong)).getCode()).isEqualTo(221);

    ObjectNode empty = paragraph();
    empty.putNull(key);
    assertThat(refuse(document(empty)).getCode()).isEqualTo(221);
  }

  @Test
  void idsAreLimitedTo64Characters() {
    assertUnchanged(document(paragraph().put("id", "a".repeat(64))));

    assertThat(refuse(document(paragraph().put("id", "a".repeat(65)))).getCode()).isEqualTo(221);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          paragraph | 'text'
          paragraph | {'type':'tableContent','rows':[]}
          paragraph | ['text']
          paragraph | [{'type':'mention','text':'a','styles':{}}]
          paragraph | [{'text':'a','styles':{}}]
          paragraph | [{'type':'text','styles':{}}]
          paragraph | [{'type':'text','text':1,'styles':{}}]
          paragraph | [{'type':'text','text':'a'}]
          paragraph | [{'type':'text','text':'a','styles':[]}]
          paragraph | [{'type':'link','href':'https://a.vn'}]
          paragraph | [{'type':'link','href':'https://a.vn','content':'a'}]
          paragraph | [{'type':'link','href':'https://a.vn','content':[{'type':'link','href':'https://a.vn','content':[]}]}]
          divider   | [{'type':'text','text':'a','styles':{}}]
          image     | {}
          table     | []
          table     | {'type':'tableContent'}
          table     | {'type':'other','rows':[]}
          table     | {'type':'tableContent','rows':[1]}
          table     | {'type':'tableContent','rows':[{}]}
          table     | {'type':'tableContent','rows':[{'cells':['a']}]}
          table     | {'type':'tableContent','rows':[{'cells':[{'type':'other','content':[],'props':{}}]}]}
          table     | {'type':'tableContent','rows':[{'cells':[{'type':'tableCell','props':{}}]}]}
          table     | {'type':'tableContent','rows':[{'cells':[{'type':'tableCell','content':[]}]}]}
          """)
  void malformedContentIsRefused(String type, String content) {
    assertThat(refuse(document(block(type, content))).getCode()).isEqualTo(221);
  }

  @ParameterizedTest
  @ValueSource(strings = {"divider", "image"})
  void blocksWithoutContentMayLeaveItOutOrSendAnEmptyArray(String type) {
    assertUnchanged(document(block(type, null)));
    assertUnchanged(document(block(type, "[]")));
  }

  @Test
  void unknownKeysAreDroppedEverywhere() {
    JsonNode document =
        json(
            """
            [{'id':'1','type':'paragraph','x':1,'props':{},'children':[],'content':[
                {'type':'text','text':'a','styles':{},'x':{'deep':[]}},
                {'type':'link','href':'https://a.vn','target':'_blank','content':[]}]},
             {'id':'2','type':'table','props':{},'children':[],'content':{
                'type':'tableContent','x':1,'rows':[{'x':1,'cells':[
                    {'type':'tableCell','x':1,'content':[],'props':{'x':1}}]}]}}]
            """);

    ValidatedDocument result = validator.validate(document);

    assertThat(result.blocks())
        .isEqualTo(
            json(
                """
                [{'id':'1','type':'paragraph','props':{},'children':[],'content':[
                    {'type':'text','text':'a','styles':{}},
                    {'type':'link','href':'https://a.vn','content':[]}]},
                 {'id':'2','type':'table','props':{},'children':[],'content':{
                    'type':'tableContent','rows':[{'cells':[
                        {'type':'tableCell','content':[],'props':{}}]}]}}]
                """));
    assertThat(result.removedValues()).isEqualTo(7);
  }

  // Styles

  @Test
  void everyKnownStyleIsKept() {
    assertUnchanged(
        document(
            styled(
                "{'bold':true,'italic':true,'underline':true,'strike':true,'code':true,"
                    + "'textColor':'red','backgroundColor':'default'}")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{'fontSize':'99px'}",
        "{'bold':'true'}",
        "{'code':1}",
        "{'textColor':'#fff'}",
        "{'textColor':'RED'}",
        "{'backgroundColor':'url(https://evil)'}",
        "{'backgroundColor':true}"
      })
  void anInvalidOrUnknownStyleIsDropped(String styles) {
    ValidatedDocument result = validator.validate(document(styled(styles)));

    assertThat(result.blocks()).isEqualTo(document(styled("{}")));
    assertThat(result.removedValues()).isEqualTo(1);
  }

  @Test
  void codeBlocksKeepOnlyPlainText() {
    String content =
        "[{'type':'text','text':'a','styles':{'bold':true}},"
            + "{'type':'link','href':'https://a.vn','content':"
            + HELLO
            + "}]";

    ValidatedDocument result = validator.validate(document(block("codeBlock", content)));

    assertThat(result.blocks().get(0).get("content"))
        .isEqualTo(
            json(
                "[{'type':'text','text':'a','styles':{}},"
                    + "{'type':'text','text':'hi','styles':{}}]"));
    assertThat(result.removedValues()).isEqualTo(2);
  }

  // URLs

  @ParameterizedTest
  @ValueSource(
      strings = {
        "notiq-asset://6f1d2c9e-3b7a-4f0e-9a51-2f7c8d1e4b60",
        "https://a.vn",
        "HTTPS://a.vn/b?c=d&e=%20#f",
        "https://my_bucket.s3.amazonaws.com/a.png",
        "https://a.vn/tiếng-việt"
      })
  void safeUrlsAreKeptOnImagesAndLinks(String url) {
    assertUnchanged(document(blockWithProp("image", "url", url)));
    assertUnchanged(document(link(url)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "javascript:alert(1)",
        "JaVaScRiPt:alert(1)",
        "  JaVaScRiPt:alert(1)",
        "java\nscript:alert(1)",
        "java\tscript:alert(1)",
        "\u0001javascript:alert(1)",
        "data:text/html,<script>alert(1)</script>",
        "data:image/png;base64,AAAA",
        "blob:https://a.vn/6f1d2c9e",
        "vbscript:x",
        "file:///etc/passwd",
        "http://a.vn",
        "//evil",
        "/relative",
        "\\\\evil",
        "https:evil",
        "https://",
        " https://a.vn",
        "https://a.vn/a b",
        "notiq-asset://",
        "notiq-asset://123",
        "notiq-asset://1-1-1-1-1",
        "notiq-asset://6f1d2c9e-3b7a-4f0e-9a51-2f7c8d1e4b60/../x"
      })
  void unsafeUrlsAreRemoved(String url) {
    assertImageUrlCleared(url);
    assertLinkBecomesText(url);
  }

  @Test
  void anEmptyLinkBecomesText() {
    assertLinkBecomesText("");
  }

  @Test
  void mailtoIsForLinksOnly() {
    assertUnchanged(document(link("mailto:an@a.vn?subject=hi")));
    assertImageUrlCleared("mailto:an@a.vn");
    assertLinkBecomesText("mailto:");
  }

  @ParameterizedTest
  @ValueSource(strings = {"https://a.vn/", "mailto:"})
  void urlsAreLimitedTo2048Characters(String start) {
    String longest = start + "a".repeat(2_048 - start.length());

    assertUnchanged(document(link(longest)));
    assertLinkBecomesText(longest + "a");
    if (start.startsWith("https")) {
      assertUnchanged(document(blockWithProp("image", "url", longest)));
      assertImageUrlCleared(longest + "a");
    }
  }

  @Test
  void aUrlThatIsNotAStringIsRemoved() {
    ObjectNode image = blockWithProps("image", "{'url':{}}");
    ObjectNode link = link("");
    ((ObjectNode) link.at("/content/1")).remove("href");

    ValidatedDocument result = validator.validate(document(image, link));

    assertThat(result.blocks().get(0).at("/props/url").textValue()).isEmpty();
    assertThat(result.blocks().get(1).at("/content/1/type").textValue()).isEqualTo("text");
    assertThat(result.removedValues()).isEqualTo(2);
  }

  // Tables

  @Test
  void tablesKeepTheirLayoutAndBothKindsOfCells() {
    String content =
        """
        {'type':'tableContent','columnWidths':[120,null,80.5],'headerRows':1,'headerCols':0,
         'rows':[{'cells':[[{'type':'text','text':'hi','styles':{}}],
            {'type':'tableCell','content':[{'type':'text','text':'hi','styles':{}}],
             'props':{'colspan':1000,'rowspan':1,'textColor':'red','backgroundColor':'default',
                      'textAlignment':'left'}}]}]}
        """;

    assertUnchanged(document(block("table", content)));
  }

  @Test
  void invalidTableValuesAreRemoved() {
    String content =
        """
        {'type':'tableContent','columnWidths':[-5,'a',10],'headerRows':-1,'headerCols':1001,
         'rows':[{'cells':[{'type':'tableCell','content':[],
             'props':{'colspan':1001,'rowspan':0,'textColor':'x'}}]}]}
        """;

    ValidatedDocument result = validator.validate(document(block("table", content)));

    assertThat(result.blocks().get(0).get("content"))
        .isEqualTo(
            json(
                "{'type':'tableContent','columnWidths':[null,null,10],"
                    + "'rows':[{'cells':[{'type':'tableCell','content':[],'props':{}}]}]}"));
    assertThat(result.removedValues()).isEqualTo(7);
  }

  @Test
  void linksInTableCellsAreCheckedToo() {
    ObjectNode table = block("table", TABLE);
    ((ArrayNode) table.at("/content/rows/0/cells"))
        .removeAll()
        .add(link("javascript:alert(1)").get("content"));

    ValidatedDocument result = validator.validate(document(table));

    assertThat(result.blocks().toString()).doesNotContain("javascript", "link");
    assertThat(result.removedValues()).isEqualTo(1);
  }

  // Limits

  @Test
  void twentyLevelsOfChildrenAreAllowedAndTwentyOneAreNot() {
    assertUnchanged(document(nested(20)));

    assertThat(refuse(document(nested(21))).getCode()).isEqualTo(222);
  }

  @Test
  void anExtremelyDeepDocumentIsRefusedWithoutOverflowingTheStack() {
    assertThat(refuse(document(nested(200_000))).getCode()).isEqualTo(222);
  }

  @Test
  void tenThousandBlocksAreAllowedAndOneMoreIsNot() {
    ArrayNode document = JSON.createArrayNode();
    ObjectNode parent = paragraph();
    document.add(parent);
    for (int i = 1; i < 10_000; i++) {
      (i % 2 == 0 ? document : (ArrayNode) parent.get("children")).add(paragraph());
    }
    assertUnchanged(document);

    document.add(paragraph());
    assertThat(refuse(document).getCode()).isEqualTo(223);
  }

  @Test
  void aMillionCharactersAreAllowedAndOneMoreIsNot() {
    ObjectNode abc = link("https://a.vn");
    ObjectNode table = block("table", TABLE);
    ((ArrayNode) table.at("/content/rows/0/cells/0")).add(json(HELLO).get(0));
    ArrayNode document = document(abc, table, withText("x".repeat(1_000_000 - "abchi".length())));
    assertUnchanged(document);

    document.add(withText("x"));
    assertThat(refuse(document).getCode()).isEqualTo(223);
  }

  // Whole documents

  @Test
  void anEmptyDocumentIsValid() {
    assertUnchanged(JSON.createArrayNode());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Tiếng Việt: ặ ễ ử đ Đ",
        "Tie\u0302\u0301ng Vie\u0323\u0302t",
        "👩‍👩‍👧‍👦 🇻🇳 ⚠️",
        "a\n\tb  <script>&amp;"
      })
  void textIsNeverChanged(String text) {
    assertUnchanged(document(withText(text)));
  }

  /** Written by hand in the shape BlockNote 0.58 exports; the viewer has no editor yet. */
  @Test
  void aRealisticDocumentRoundTripsByteForByte() throws IOException {
    try (InputStream in = getClass().getResourceAsStream("/documents/realistic-document.json")) {
      assertUnchanged(JSON.readTree(in));
    }
  }

  @Test
  void theDocumentPassedInIsNotModified() {
    ArrayNode document = document(link("javascript:alert(1)"));
    JsonNode before = document.deepCopy();

    validator.validate(document);

    assertThat(document).isEqualTo(before);
  }

  @Test
  void aDocumentOf2000BlocksTakesLessThan20Milliseconds() {
    ArrayNode document = JSON.createArrayNode();
    for (int i = 0; i < 2_000; i++) {
      document.add(link("https://a.vn/" + i));
    }

    // The best run, so that JIT warm-up and a busy CI machine don't decide the result.
    long best = Long.MAX_VALUE;
    for (int i = 0; i < 50; i++) {
      long start = System.nanoTime();
      validator.validate(document);
      best = Math.min(best, System.nanoTime() - start);
    }

    assertThat(best).isLessThan(20_000_000L);
  }

  private void assertUnchanged(JsonNode document) {
    ValidatedDocument result = validator.validate(document);

    assertThat(result.removedValues()).isZero();
    assertThat(result.blocks().toString()).isEqualTo(document.toString());
  }

  private void assertImageUrlCleared(String url) {
    ValidatedDocument result = validator.validate(document(blockWithProp("image", "url", url)));

    assertThat(result.blocks()).isEqualTo(document(blockWithProp("image", "url", "")));
    assertThat(result.removedValues()).isEqualTo(1);
  }

  private void assertLinkBecomesText(String href) {
    ValidatedDocument result = validator.validate(document(link(href)));

    assertThat(result.blocks().get(0).get("content"))
        .isEqualTo(
            json(
                "[{'type':'text','text':'a','styles':{}},"
                    + "{'type':'text','text':'b','styles':{'bold':true}},"
                    + "{'type':'text','text':'c','styles':{}}]"));
    assertThat(result.removedValues()).isEqualTo(1);
  }

  private ContentException refuse(JsonNode document) {
    ContentException error =
        catchThrowableOfType(ContentException.class, () -> validator.validate(document));
    assertThat(error).isNotNull();
    return error;
  }

  private static ArrayNode document(JsonNode... blocks) {
    ArrayNode document = JSON.createArrayNode();
    for (JsonNode block : blocks) {
      document.add(block);
    }
    return document;
  }

  private static ObjectNode block(String type, String content) {
    ObjectNode block = JSON.createObjectNode().put("id", "b1").put("type", type);
    block.putObject("props");
    if (content != null) {
      block.set("content", json(content));
    }
    block.putArray("children");
    return block;
  }

  private static ObjectNode paragraph() {
    return block("paragraph", "[]");
  }

  private static ObjectNode blockWithProps(String type, String props) {
    String content =
        switch (type) {
          case "table" -> TABLE;
          case "divider", "image" -> null;
          default -> HELLO;
        };
    ObjectNode block = block(type, content);
    block.set("props", json(props));
    return block;
  }

  private static ObjectNode blockWithProp(String type, String prop, String value) {
    ObjectNode block = blockWithProps(type, "{}");
    ((ObjectNode) block.get("props")).put(prop, value);
    return block;
  }

  private static ObjectNode styled(String styles) {
    return block("paragraph", "[{'type':'text','text':'a','styles':" + styles + "}]");
  }

  private static ObjectNode withText(String text) {
    ObjectNode block = styled("{}");
    ((ObjectNode) block.at("/content/0")).put("text", text);
    return block;
  }

  /** "a", then "b" in bold as a link, then "c". */
  private static ObjectNode link(String href) {
    ObjectNode block =
        block(
            "paragraph",
            "[{'type':'text','text':'a','styles':{}},"
                + "{'type':'link','href':'','content':"
                + "[{'type':'text','text':'b','styles':{'bold':true}}]},"
                + "{'type':'text','text':'c','styles':{}}]");
    ((ObjectNode) block.at("/content/1")).put("href", href);
    return block;
  }

  /** A block with {@code levels} levels of children below it. */
  private static ObjectNode nested(int levels) {
    ObjectNode block = paragraph();
    for (int i = 0; i < levels; i++) {
      ObjectNode parent = paragraph();
      parent.putArray("children").add(block);
      block = parent;
    }
    return block;
  }

  private static JsonNode json(String json) {
    try {
      return JSON.readTree(json.replace('\'', '"'));
    } catch (JsonProcessingException ex) {
      throw new IllegalArgumentException(json, ex);
    }
  }
}
