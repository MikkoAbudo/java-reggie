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
package com.datadoghq.reggie.codegen.codegen;

import com.datadoghq.reggie.codegen.automaton.CharSet;
import java.util.regex.Pattern;

/** Class constants for generated range checks. A pair of UTF-16 units holds one endpoint. */
final class CodePointRanges {
  private CodePointRanges() {}

  static String encode(CharSet chars) {
    StringBuilder ranges = new StringBuilder();
    for (var r : chars.getRanges()) add(ranges, r.start, r.end);
    return ranges.toString();
  }

  private static void add(StringBuilder ranges, int lo, int hi) {
    ranges
        .append((char) (lo >>> 16))
        .append((char) lo)
        .append((char) (hi >>> 16))
        .append((char) hi);
  }

  /**
   * Resolve Java property names, intersections and case folds once, never against user input. Only
   * the resulting intervals are embedded in a matcher class.
   */
  static String compile(String expression, int flags) {
    boolean ascii =
        (flags & Pattern.UNICODE_CHARACTER_CLASS) == 0
            && (flags & (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE))
                != (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
            && asciiClass(expression);
    var matcher = Pattern.compile(expression, flags).matcher("");
    StringBuilder ranges = new StringBuilder(), ch = new StringBuilder(2);
    int last = ascii ? 127 : Character.MAX_CODE_POINT;
    int start = -1;
    for (int cp = 0; cp <= last; cp++) {
      ch.setLength(0);
      ch.appendCodePoint(cp);
      if (matcher.reset(ch).matches()) {
        if (start == -1) start = cp;
      } else if (start != -1) {
        add(ranges, start, cp - 1);
        start = -1;
      }
    }
    if (start != -1) add(ranges, start, last);
    return ranges.toString();
  }

  private static boolean asciiClass(String expr) {
    if (expr.equals("\\d") || expr.equals("\\s") || expr.equals("\\w")) return true;
    if (!expr.startsWith("[")) return false;
    for (int i = 1; i < expr.length(); i++) {
      char ch = expr.charAt(i);
      if (ch > 127 || ch == '^' || ch == '\\') return false;
    }
    return true;
  }
}
