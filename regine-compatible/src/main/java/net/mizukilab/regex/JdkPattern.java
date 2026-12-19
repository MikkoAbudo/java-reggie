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

import java.io.Serial;

/** Always uses java.util.regex, including for expressions also supported by Reggie. */
public final class JdkPattern extends Pattern {
  private static final long serialVersionUID = 1L;

  JdkPattern(java.util.regex.Pattern pattern) {
    super(pattern);
  }

  // The JDK defers parsing after deserialization until the first matcher. Resolve inline
  // flags and named groups before exposing the pattern again.
  @Serial
  private Object readResolve() {
    jdk.matcher("");
    return this;
  }

  public static JdkPattern compile(String regex) {
    return compile(regex, 0);
  }

  public static JdkPattern compile(String regex, int flags) {
    return new JdkPattern(java.util.regex.Pattern.compile(regex, flags));
  }

  public static boolean matches(String regex, CharSequence input) {
    return java.util.regex.Pattern.matches(regex, input);
  }

  @Override
  public Matcher matcher(CharSequence input) {
    return new JdkMatcher(this, input);
  }
}
