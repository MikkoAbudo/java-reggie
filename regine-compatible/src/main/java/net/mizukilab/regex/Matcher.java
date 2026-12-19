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

import com.datadoghq.reggie.runtime.CompiledRegex.Operation;
import com.datadoghq.reggie.runtime.RegexFrame;
import java.util.*;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** One mutable match over a live input. */
public abstract class Matcher implements MatchResult {
  private Pattern source;
  CharSequence input;
  int from, to, previous = -1;
  boolean transparent, anchoring = true;
  private boolean hit, required;
  private int last, first = -1, append;
  int changes;
  RegexFrame frame;
  private RegexFrame result;

  Matcher(Pattern pattern, CharSequence input) {
    source = pattern;
    this.input = input;
    to = input.length();
  }

  abstract RegexFrame advance(Operation op, int start);

  public Pattern pattern() {
    return source;
  }

  public Matcher usePattern(Pattern next) {
    if (next == null) throw new IllegalArgumentException("Pattern cannot be null");
    source = next;
    frame = null;
    result = null;
    changes++;
    return this;
  }

  private boolean run(Operation op, int start) {
    changes++;
    result = advance(op, start);
    boolean found = result.matched();
    hit = result.hitEnd();
    required = result.requireEnd();
    first = found ? result.start(0) : -1;
    if (found) last = result.end(0);
    previous = last;
    return found;
  }

  public boolean matches() {
    return run(Operation.MATCH, from);
  }

  public boolean lookingAt() {
    return run(Operation.LOOKING_AT, from);
  }

  public boolean find() {
    int start = last == first ? last + 1 : last;
    if (start > to) {
      result = null;
      return false;
    }
    return run(Operation.FIND, Math.max(start, from));
  }

  public boolean find(int start) {
    if (start < 0 || start > input.length())
      throw new IndexOutOfBoundsException("Illegal start index");
    reset();
    return run(Operation.FIND, start);
  }

  public Matcher reset() {
    return region(0, input.length());
  }

  public Matcher reset(CharSequence input) {
    this.input = Objects.requireNonNull(input);
    return reset();
  }

  public Matcher region(int start, int end) {
    Objects.checkFromToIndex(start, end, input.length());
    from = start;
    to = end;
    first = previous = -1;
    last = append = 0;
    result = null;
    changes++;
    return this;
  }

  public int regionStart() {
    return from;
  }

  public int regionEnd() {
    return to;
  }

  public boolean hasTransparentBounds() {
    return transparent;
  }

  public Matcher useTransparentBounds(boolean enabled) {
    transparent = enabled;
    return this;
  }

  public boolean hasAnchoringBounds() {
    return anchoring;
  }

  public Matcher useAnchoringBounds(boolean enabled) {
    anchoring = enabled;
    return this;
  }

  public boolean hitEnd() {
    return hit;
  }

  public boolean requireEnd() {
    return required;
  }

  @Override
  public boolean hasMatch() {
    return first >= 0;
  }

  @Override
  public Map<String, Integer> namedGroups() {
    return pattern().namedGroups();
  }

  @Override
  public int groupCount() {
    return source.code.groupCount();
  }

  private void check(int group) {
    if (!hasMatch()) throw new IllegalStateException("No match found");
    if (group < 0 || group > groupCount()) throw new IndexOutOfBoundsException("No group " + group);
  }

  @Override
  public int start() {
    check(0);
    return first;
  }

  @Override
  public int end() {
    check(0);
    return last;
  }

  @Override
  public int start(int group) {
    check(group);
    return result == null ? -1 : result.start(group);
  }

  @Override
  public int end(int group) {
    check(group);
    return result == null ? -1 : result.end(group);
  }

  @Override
  public String group() {
    return group(0);
  }

  @Override
  public String group(int group) {
    int start = start(group);
    return start < 0 ? null : input.subSequence(start, end(group)).toString();
  }

  public MatchResult toMatchResult() {
    return new MatchSnapshot(this, input);
  }

  public Stream<MatchResult> results() {
    var it = new MatchResults(this);
    return StreamSupport.stream(
        Spliterators.spliteratorUnknownSize(it, Spliterator.ORDERED | Spliterator.NONNULL), false);
  }

  public static String quoteReplacement(String s) {
    return java.util.regex.Matcher.quoteReplacement(s);
  }

  public Matcher appendReplacement(StringBuilder out, String replacement) {
    check(0);
    String value = Replacement.expand(this, replacement);
    out.append(input, append, start()).append(value);
    append = end();
    changes++;
    return this;
  }

  public Matcher appendReplacement(StringBuffer out, String replacement) {
    var b = new StringBuilder();
    appendReplacement(b, replacement);
    out.append(b);
    return this;
  }

  public StringBuilder appendTail(StringBuilder out) {
    return out.append(input, append, input.length());
  }

  public StringBuffer appendTail(StringBuffer out) {
    return out.append(input, append, input.length());
  }

  public String replaceAll(String replacement) {
    return replace(m -> replacement, false);
  }

  public String replaceFirst(String replacement) {
    Objects.requireNonNull(replacement);
    return replace(m -> replacement, true);
  }

  public String replaceAll(Function<MatchResult, String> replacement) {
    return replace(replacement, false);
  }

  public String replaceFirst(Function<MatchResult, String> replacement) {
    return replace(replacement, true);
  }

  private String replace(Function<MatchResult, String> replacement, boolean once) {
    Objects.requireNonNull(replacement);
    reset();
    var b = new StringBuilder();
    while (find()) {
      int version = changes;
      String value = replacement.apply(this);
      if (version != changes) throw new ConcurrentModificationException();
      appendReplacement(b, value);
      if (once) break;
    }
    return appendTail(b).toString();
  }

  @Override
  public String toString() {
    return "java.util.regex.Matcher[pattern="
        + pattern()
        + " region="
        + regionStart()
        + ","
        + regionEnd()
        + " lastmatch="
        + (hasMatch() ? group() : "")
        + "]";
  }
}
