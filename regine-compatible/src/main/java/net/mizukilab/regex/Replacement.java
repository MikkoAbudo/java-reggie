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
package net.mizukilab.regex;

/** Expands Java replacement references without running another search. */
final class Replacement {
  private Replacement() {}

  static String expand(Matcher m, String s) {
    var out = new StringBuilder();
    for (int i = 0; i < s.length(); ) {
      char ch = s.charAt(i++);
      if (ch == '\\') {
        if (i == s.length()) throw new IllegalArgumentException("Missing escaped character");
        out.append(s.charAt(i++));
      } else if (ch == '$') {
        if (i == s.length()) throw new IllegalArgumentException("Missing group reference");
        String group;
        if (s.charAt(i) == '{') {
          int end = s.indexOf('}', ++i);
          if (end < 0) throw new IllegalArgumentException("Missing } in group reference");
          group = m.group(s.substring(i, end));
          i = end + 1;
        } else {
          int n = s.charAt(i++) - '0';
          if (n < 0 || n > 9) throw new IllegalArgumentException("Illegal group reference");
          while (i < s.length()) {
            int digit = s.charAt(i) - '0';
            if (digit < 0 || digit > 9 || 10 * n + digit > m.groupCount()) break;
            n = n * 10 + digit;
            i++;
          }
          group = m.group(n);
        }
        if (group != null) out.append(group);
      } else out.append(ch);
    }
    return out.toString();
  }
}
