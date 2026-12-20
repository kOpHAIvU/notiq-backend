package com.pdfdesk.service.pages.repository;

import com.pdfdesk.service.pages.model.Page;
import com.pdfdesk.service.pages.model.PageIcon;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * The attributes one write changes. Only these are sent, so a concurrent edit of another attribute
 * survives. A {@code null} value removes the attribute, which also drops the page from a sparse
 * index keyed on it.
 */
@EqualsAndHashCode
@ToString
public class PageUpdate {
  private final Map<String, AttributeValue> values = new LinkedHashMap<>();

  public PageUpdate set(String attribute, String value) {
    values.put(attribute, value == null ? null : AttributeValue.fromS(value));
    return this;
  }

  public PageUpdate set(String attribute, boolean value) {
    values.put(attribute, AttributeValue.fromBool(value));
    return this;
  }

  public PageUpdate icon(PageIcon icon) {
    values.put(
        "icon",
        icon == null
            ? null
            : AttributeValue.fromM(
                Map.of(
                    "type", AttributeValue.fromS(icon.getType().name()),
                    "value", AttributeValue.fromS(icon.getValue()))));
    return this;
  }

  public PageUpdate parent(String ownerId, String parentId) {
    return set("parentId", parentId).set("ownerParent", Page.ownerParentKey(ownerId, parentId));
  }

  public boolean isEmpty() {
    return values.isEmpty();
  }

  String expression() {
    List<String> sets = new ArrayList<>();
    List<String> removes = new ArrayList<>();
    values.forEach(
        (name, value) -> {
          if (value == null) {
            removes.add("#" + name);
          } else {
            sets.add("#" + name + " = :" + name);
          }
        });
    String set = sets.isEmpty() ? "" : "SET " + String.join(", ", sets);
    String remove = removes.isEmpty() ? "" : " REMOVE " + String.join(", ", removes);
    return (set + remove).trim();
  }

  Map<String, String> names() {
    Map<String, String> names = new HashMap<>();
    values.keySet().forEach(name -> names.put("#" + name, name));
    return names;
  }

  /** The expression values, plus the {@code :me} every page condition uses. */
  Map<String, AttributeValue> valuesWithOwner(String ownerId) {
    Map<String, AttributeValue> result = new HashMap<>();
    values.forEach(
        (name, value) -> {
          if (value != null) {
            result.put(":" + name, value);
          }
        });
    result.put(":me", AttributeValue.fromS(ownerId));
    return result;
  }
}
