package com.pdfdesk.service.pages.service;

import com.pdfdesk.service.pages.exception.PageErrorCode;
import com.pdfdesk.service.pages.exception.PageException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Sibling order keys, compatible with the {@code fractional-indexing} npm package the viewer uses:
 * it throws on keys it couldn't have made, so the keys made here follow the same format.
 *
 * <p>A key is an integer part, whose first letter gives its length ({@code a} = 1 digit, {@code b}
 * = 2, …; {@code Z}, {@code Y}, … for the negative side), then an optional fraction that never ends
 * in {@code 0}. Plain string order is sibling order.
 */
final class PagePositions {
  /** Past this length, the siblings get fresh short keys. */
  static final int REBALANCE_LENGTH = 50;

  private static final Pattern FORMAT = Pattern.compile("[0-9A-Za-z]{1,64}");
  private static final String DIGITS =
      "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  private static final String FIRST = "a0";
  private static final String SMALLEST_INTEGER = "A" + "0".repeat(26);

  private PagePositions() {}

  static String validate(String position) {
    if (position == null || !FORMAT.matcher(position).matches()) {
      throw new PageException(PageErrorCode.INVALID_POSITION);
    }
    return position;
  }

  /** {@code count} short keys in order: a0, a1, … az, b00, … */
  static List<String> sequence(int count) {
    List<String> keys = new ArrayList<>(count);
    String key = FIRST;
    for (int i = 0; i < count; i++) {
      keys.add(key);
      key = increment(key);
    }
    return keys;
  }

  /**
   * A key after {@code before} and, unless it is null, before {@code after}. Empty when there is
   * none or it would be long enough to need a rebalance, or when a stored key isn't in the format.
   */
  static Optional<String> between(String before, String after) {
    if (!isOrderKey(before)
        || (after != null && (!isOrderKey(after) || before.compareTo(after) >= 0))) {
      return Optional.empty();
    }
    String integer = integerPart(before);
    String fraction = before.substring(integer.length());
    String key;
    if (after != null && integer.equals(integerPart(after))) {
      key = integer + midpoint(fraction, after.substring(integer.length()));
    } else {
      String next = increment(integer);
      boolean fits = next != null && (after == null || next.compareTo(after) < 0);
      key = fits ? next : integer + midpoint(fraction, null);
    }
    return key.length() > REBALANCE_LENGTH ? Optional.empty() : Optional.of(key);
  }

  private static boolean isOrderKey(String key) {
    if (!FORMAT.matcher(key).matches() || Character.isDigit(key.charAt(0))) {
      return false;
    }
    int integerLength = integerLength(key.charAt(0));
    return key.length() >= integerLength
        && (key.length() == integerLength || !key.endsWith("0"))
        && !key.equals(SMALLEST_INTEGER);
  }

  private static int integerLength(char head) {
    return head >= 'a' ? head - 'a' + 2 : 'Z' - head + 2;
  }

  private static String integerPart(String key) {
    return key.substring(0, integerLength(key.charAt(0)));
  }

  /** The next integer part, or null after the largest one. */
  private static String increment(String integer) {
    char head = integer.charAt(0);
    StringBuilder digits = new StringBuilder(integer.substring(1));
    for (int i = digits.length() - 1; i >= 0; i--) {
      int digit = DIGITS.indexOf(digits.charAt(i)) + 1;
      if (digit < DIGITS.length()) {
        digits.setCharAt(i, DIGITS.charAt(digit));
        return head + digits.toString();
      }
      digits.setCharAt(i, '0');
    }
    if (head == 'Z') {
      return FIRST;
    }
    if (head == 'z') {
      return null;
    }
    char nextHead = (char) (head + 1);
    if (nextHead > 'a') {
      digits.append('0');
    } else {
      digits.setLength(digits.length() - 1);
    }
    return nextHead + digits.toString();
  }

  /** A fraction strictly between {@code low} and {@code high} (null = 1), without a trailing 0. */
  private static String midpoint(String low, String high) {
    if (high != null) {
      int common = 0;
      while (common < high.length()
          && high.charAt(common) == (common < low.length() ? low.charAt(common) : '0')) {
        common++;
      }
      if (common > 0) {
        return high.substring(0, common)
            + midpoint(low.substring(Math.min(common, low.length())), high.substring(common));
      }
    }
    int lowDigit = low.isEmpty() ? 0 : DIGITS.indexOf(low.charAt(0));
    int highDigit = high == null ? DIGITS.length() : DIGITS.indexOf(high.charAt(0));
    if (highDigit - lowDigit > 1) {
      return String.valueOf(DIGITS.charAt((lowDigit + highDigit + 1) / 2));
    }
    if (high != null && high.length() > 1) {
      return high.substring(0, 1);
    }
    return DIGITS.charAt(lowDigit) + midpoint(low.isEmpty() ? "" : low.substring(1), null);
  }
}
