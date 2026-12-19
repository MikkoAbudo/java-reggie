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

import com.datadoghq.reggie.UnsupportedPatternException;
import java.io.Serializable;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A Java 21 pattern shared by any number of independent matchers. Compilation checks the JDK syntax
 * and flags first, then selects Reggie when it can represent the expression.
 */
public abstract class Pattern implements Serializable {
  private static final long serialVersionUID = 1L;
  public static final int UNIX_LINES = java.util.regex.Pattern.UNIX_LINES;
  public static final int CASE_INSENSITIVE = java.util.regex.Pattern.CASE_INSENSITIVE;
  public static final int COMMENTS = java.util.regex.Pattern.COMMENTS;
  public static final int MULTILINE = java.util.regex.Pattern.MULTILINE;
  public static final int LITERAL = java.util.regex.Pattern.LITERAL;
  public static final int DOTALL = java.util.regex.Pattern.DOTALL;
  public static final int UNICODE_CASE = java.util.regex.Pattern.UNICODE_CASE;
  public static final int CANON_EQ = java.util.regex.Pattern.CANON_EQ;
  public static final int UNICODE_CHARACTER_CLASS = java.util.regex.Pattern.UNICODE_CHARACTER_CLASS;

  final java.util.regex.Pattern jdk;

  Pattern(java.util.regex.Pattern jdk) {
    this.jdk = jdk;
  }

  public static Pattern compile(String regex) {
    return compile(regex, 0);
  }

  /** Invalid expressions and unknown flag bits fail exactly where the JDK rejects them. */
  public static Pattern compile(String regex, int flags) {
    var jdk = java.util.regex.Pattern.compile(regex, flags);
    try {
      return new ReggiePattern(jdk, flags);
    } catch (UnsupportedPatternException unsupported) {
      return new JdkPattern(jdk);
    }
  }

  public abstract Matcher matcher(CharSequence input);

  public String pattern() {
    return jdk.pattern();
  }

  @Override
  public String toString() {
    return pattern();
  }

  public int flags() {
    return jdk.flags();
  }

  public static boolean matches(String regex, CharSequence input) {
    return compile(regex).matcher(input).matches();
  }

  public static String quote(String s) {
    return java.util.regex.Pattern.quote(s);
  }

  public Map<String, Integer> namedGroups() {
    return jdk.namedGroups();
  }

  public String[] split(CharSequence input, int limit) {
    return jdk.split(input, limit);
  }

  public String[] split(CharSequence input) {
    return jdk.split(input);
  }

  public String[] splitWithDelimiters(CharSequence input, int limit) {
    return jdk.splitWithDelimiters(input, limit);
  }

  public Stream<String> splitAsStream(CharSequence input) {
    return jdk.splitAsStream(input);
  }

  public Predicate<String> asPredicate() {
    return input -> matcher(input).find();
  }

  public Predicate<String> asMatchPredicate() {
    return input -> matcher(input).matches();
  }
}
