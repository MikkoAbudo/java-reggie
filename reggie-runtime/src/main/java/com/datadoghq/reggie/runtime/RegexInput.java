/*
 * Copyright 2026-Present Datadog, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.datadoghq.reggie.runtime;

import static java.util.regex.Pattern.*;

import java.text.BreakIterator;
import java.util.Locale;

/** Input operations used by generated classes. Offsets and bounds are UTF-16 indices. */
public class RegexInput {
  private static final long MAX_STEPS = Long.getLong("reggie.countedloop.maxSteps", 2_000_000L);
  private static final long PER_CHAR = Long.getLong("reggie.countedloop.stepsPerChar", 16384L);
  private long remaining, attempt;
  CharSequence input;
  int from, to, previous;
  boolean transparent, anchoring;
  int pos, low, high;
  boolean hitEnd, requireEnd;
  private BreakIterator graphemes;

  RegexInput() {}

  final void resetInput(
      CharSequence input, int from, int to, int previous, boolean transparent, boolean anchoring) {
    hitEnd = requireEnd = false;
    graphemes = null;
    this.input = input;
    this.from = from;
    this.to = to;
    this.previous = previous;
    this.transparent = transparent;
    this.anchoring = anchoring;
    remaining = MAX_STEPS + PER_CHAR * (to - from);
    low = from;
    high = to;
  }

  public final boolean hitEnd() {
    return hitEnd;
  }

  public final boolean requireEnd() {
    return requireEnd;
  }

  /** Check the same step limit and region end as a greedy repeat before testing the unit. */
  public final int scanChar() {
    tick();
    if (pos < high) return input.charAt(pos);
    hitEnd = true;
    return -1;
  }

  /** Consume the matching prefix in blocks. The emitted scalar loop tests the tail and hitEnd. */
  public final int scanBlocks(String bounds, int max) {
    int length = max < 0 ? high - pos : Math.min(max, high - pos);
    if (length < 64
        || !(input instanceof String text)
        || !SWARUtils.isEnabled()
        || !StringView.isZeroCopyAvailable()) return 0;
    var view = StringView.of(text);
    int limit = pos + (int) Math.min(length, Math.min(attempt, remaining));
    int end = SWARUtils.scanRanges(view, pos, limit, bounds, true);
    int count = end - pos;
    pos = end;
    attempt -= count;
    remaining -= count;
    return count;
  }

  public final void advanceChar() {
    pos++;
  }

  private int read() {
    if (pos >= high) {
      hitEnd = true;
      return -1;
    }
    return pos + 1 < high ? Character.codePointAt(input, pos) : input.charAt(pos);
  }

  static int fold(int cp, int flags) {
    if ((flags & CASE_INSENSITIVE) == 0) return cp;
    if ((flags & (UNICODE_CASE | UNICODE_CHARACTER_CLASS)) != 0)
      return Character.toLowerCase(Character.toUpperCase(cp));
    return cp >= 'A' && cp <= 'Z' ? cp + 32 : cp;
  }

  final void beginAttempt() {
    attempt = MAX_STEPS;
  }

  final void tick() {
    if (--attempt < 0 || --remaining < 0)
      throw new MatchBudgetExceededException("Generated regex exceeded its match step limit");
  }

  final boolean compareSpan(int start, int end, int flags) {
    if (end - start > high - pos) {
      hitEnd = true;
      return false;
    }
    while (start < end) {
      tick();
      int cp = start + 1 < end ? Character.codePointAt(input, start) : input.charAt(start);
      if (!point(cp, flags)) return false;
      start += Character.charCount(cp);
    }
    return true;
  }

  public final boolean literal(String value) {
    for (int i = 0; i < value.length(); i++) if (!point(value.charAt(i), 0)) return false;
    return true;
  }

  public final boolean point(int expected, int flags) {
    int cp = read();
    if (cp < 0 || fold(cp, flags) != fold(expected, flags)) return false;
    pos += Character.charCount(cp);
    return true;
  }

  public final boolean dot(int flags) {
    int cp = read();
    if (cp < 0 || ((flags & DOTALL) == 0 && line(cp, flags))) return false;
    pos += Character.charCount(cp);
    return true;
  }

  /** Sorted inclusive intervals, with each code point stored as two unsigned shorts. */
  public final boolean ranges(String ranges, boolean invert) {
    int cp = read();
    if (cp < 0) return false;
    int left = 0, right = ranges.length() / 4;
    while (left < right) {
      int mid = (left + right) >>> 1;
      if (endpoint(ranges, mid * 4 + 2) < cp) left = mid + 1;
      else right = mid;
    }
    boolean found = left * 4 < ranges.length() && endpoint(ranges, left * 4) <= cp;
    if (found == invert) return false;
    pos += Character.charCount(cp);
    return true;
  }

  private static int endpoint(String s, int i) {
    return s.charAt(i) << 16 | s.charAt(i + 1);
  }

  private static boolean line(int ch, int flags) {
    return ch == '\n'
        || ((flags & UNIX_LINES) == 0
            && (ch == '\r' || ch == 0x85 || ch == 0x2028 || ch == 0x2029));
  }

  private boolean insideCRLF(int lo, int hi, int flags) {
    return (flags & UNIX_LINES) == 0
        && pos > lo
        && pos < hi
        && input.charAt(pos - 1) == '\r'
        && input.charAt(pos) == '\n';
  }

  public final boolean beginning(int flags) {
    int lo = anchoring ? low : 0, hi = anchoring ? high : input.length();
    if ((flags & MULTILINE) == 0) return pos == lo;
    if (pos >= hi) {
      hitEnd = true;
      return false;
    }
    return pos == lo
        || pos > lo && line(input.charAt(pos - 1), flags) && !insideCRLF(lo, hi, flags);
  }

  public final boolean absoluteEnd() {
    if (pos != (anchoring ? high : input.length())) return false;
    hitEnd = true;
    return true;
  }

  public final boolean ending(int flags) {
    int hi = anchoring ? high : input.length();
    if (pos == hi) {
      hitEnd = requireEnd = true;
      return true;
    }
    if (pos > hi || !line(input.charAt(pos), flags) || insideCRLF(anchoring ? low : 0, hi, flags))
      return false;
    if ((flags & MULTILINE) != 0) return true;
    if (pos == hi - 1
        || pos == hi - 2 && input.charAt(pos) == '\r' && input.charAt(pos + 1) == '\n') {
      hitEnd = requireEnd = true;
      return true;
    }
    return false;
  }

  public final boolean previous() {
    return pos == previous;
  }

  private static boolean word(int cp, boolean unicode) {
    if (!unicode)
      return cp == '_'
          || cp >= 'a' && cp <= 'z'
          || cp >= 'A' && cp <= 'Z'
          || cp >= '0' && cp <= '9';
    return Character.isAlphabetic(cp)
        || Character.isDigit(cp)
        || cp == 0x200c
        || cp == 0x200d
        || switch (Character.getType(cp)) {
          case Character.NON_SPACING_MARK,
              Character.ENCLOSING_MARK,
              Character.COMBINING_SPACING_MARK,
              Character.CONNECTOR_PUNCTUATION ->
              true;
          default -> false;
        };
  }

  public final boolean boundary(boolean positive, int flags) {
    int lo = transparent ? 0 : low, hi = transparent ? input.length() : high;
    boolean unicode = (flags & UNICODE_CHARACTER_CLASS) != 0;
    if (pos == hi) hitEnd = requireEnd = true;
    boolean left = pos > lo && word(Character.codePointBefore(input, pos), unicode);
    boolean right = pos < hi && word(Character.codePointAt(input, pos), unicode);
    return (left != right) == positive;
  }

  public final boolean grapheme(boolean boundary) {
    if (pos >= high) {
      hitEnd = true;
      if (boundary) requireEnd = true;
      return boundary;
    }
    if (graphemes == null) {
      graphemes = BreakIterator.getCharacterInstance(Locale.ROOT);
      graphemes.setText(input.toString());
    }
    if (boundary) return pos == low || graphemes.isBoundary(pos);
    pos = Math.min(high, graphemes.following(pos));
    return true;
  }
}
