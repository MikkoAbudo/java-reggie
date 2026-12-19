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

import com.datadoghq.reggie.runtime.CompiledRegex;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Immutable Java 21 pattern backed by generated JVM bytecode. */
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

  private final String expression;
  private final int flags;
  private final transient Map<String, Integer> names;
  final transient CompiledRegex code;

  Pattern(java.util.regex.Pattern syntax, CompiledRegex code) {
    expression = syntax.pattern();
    flags = syntax.flags();
    names = Map.copyOf(syntax.namedGroups());
    this.code = code;
  }

  public static Pattern compile(String regex) {
    return compile(regex, 0);
  }

  /** Invalid expressions and unknown flag bits fail exactly where the JDK rejects them. */
  public static Pattern compile(String regex, int flags) {
    return ReggiePattern.compile(regex, flags);
  }

  public abstract Matcher matcher(CharSequence input);

  public String pattern() {
    return expression;
  }

  @Override
  public String toString() {
    return pattern();
  }

  public int flags() {
    return flags;
  }

  public static boolean matches(String regex, CharSequence input) {
    return compile(regex).matcher(input).matches();
  }

  public static String quote(String s) {
    return java.util.regex.Pattern.quote(s);
  }

  public Map<String, Integer> namedGroups() {
    return names;
  }

  public String[] split(CharSequence input, int limit) {
    return split(input, limit, false);
  }

  public String[] split(CharSequence input) {
    return split(input, 0);
  }

  public String[] splitWithDelimiters(CharSequence input, int limit) {
    return split(input, limit, true);
  }

  private String[] split(CharSequence input, int limit, boolean delimiters) {
    Matcher m = matcher(input);
    var parts = new ArrayList<String>();
    int last = 0, count = 0;
    while ((limit <= 0 || count < limit - 1) && m.find()) {
      if (last == 0 && m.end() == 0) continue;
      parts.add(input.subSequence(last, m.start()).toString());
      if (delimiters) parts.add(m.group());
      last = m.end();
      count++;
    }
    if (count == 0) return new String[] {input.toString()};
    parts.add(input.subSequence(last, input.length()).toString());
    if (limit == 0) while (!parts.isEmpty() && parts.getLast().isEmpty()) parts.removeLast();
    return parts.toArray(String[]::new);
  }

  public Stream<String> splitAsStream(CharSequence input) {
    java.util.Objects.requireNonNull(input);
    return Stream.of(input).flatMap(s -> java.util.Arrays.stream(split(s)));
  }

  public Predicate<String> asPredicate() {
    return input -> matcher(input).find();
  }

  public Predicate<String> asMatchPredicate() {
    return input -> matcher(input).matches();
  }
}
