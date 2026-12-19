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

import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.stream.Stream;

/**
 * A stateful, single-threaded match over one input. Match results use the JDK interface. Operations
 * that need the JDK's region, replacement or stream state share one JDK matcher.
 */
public abstract class Matcher implements MatchResult {
  private Pattern pattern;

  Matcher(Pattern pattern) {
    this.pattern = pattern;
  }

  abstract java.util.regex.Matcher jdk();

  public Pattern pattern() {
    return pattern;
  }

  public Matcher usePattern(Pattern next) {
    if (next == null) throw new IllegalArgumentException("Pattern cannot be null");
    jdk().usePattern(next.jdk);
    pattern = next;
    return this;
  }

  public abstract boolean matches();

  public abstract boolean find();

  public abstract boolean find(int start);

  public boolean lookingAt() {
    return jdk().lookingAt();
  }

  public Matcher reset() {
    jdk().reset();
    return this;
  }

  public Matcher reset(CharSequence input) {
    jdk().reset(input);
    return this;
  }

  public MatchResult toMatchResult() {
    return jdk().toMatchResult();
  }

  @Override
  public boolean hasMatch() {
    return jdk().hasMatch();
  }

  @Override
  public Map<String, Integer> namedGroups() {
    return pattern.namedGroups();
  }

  @Override
  public int groupCount() {
    return jdk().groupCount();
  }

  private int groupIndex(String name) {
    Objects.requireNonNull(name, "Group name");
    if (!hasMatch()) throw new IllegalStateException("No match found");
    Integer index = namedGroups().get(name);
    if (index == null) throw new IllegalArgumentException("No group with name <" + name + ">");
    return index;
  }

  @Override
  public int start() {
    return jdk().start();
  }

  @Override
  public int start(int group) {
    return jdk().start(group);
  }

  @Override
  public int start(String name) {
    return start(groupIndex(name));
  }

  @Override
  public int end() {
    return jdk().end();
  }

  @Override
  public int end(int group) {
    return jdk().end(group);
  }

  @Override
  public int end(String name) {
    return end(groupIndex(name));
  }

  @Override
  public String group() {
    return jdk().group();
  }

  @Override
  public String group(int group) {
    return jdk().group(group);
  }

  @Override
  public String group(String name) {
    return group(groupIndex(name));
  }

  public static String quoteReplacement(String s) {
    return java.util.regex.Matcher.quoteReplacement(s);
  }

  public Matcher appendReplacement(StringBuilder out, String replacement) {
    jdk().appendReplacement(out, replacement);
    return this;
  }

  public StringBuilder appendTail(StringBuilder out) {
    return jdk().appendTail(out);
  }

  public Matcher appendReplacement(StringBuffer out, String replacement) {
    jdk().appendReplacement(out, replacement);
    return this;
  }

  public StringBuffer appendTail(StringBuffer out) {
    return jdk().appendTail(out);
  }

  public String replaceAll(String replacement) {
    return jdk().replaceAll(replacement);
  }

  public String replaceAll(Function<MatchResult, String> replacement) {
    return jdk().replaceAll(replacement);
  }

  public String replaceFirst(String replacement) {
    return jdk().replaceFirst(replacement);
  }

  public String replaceFirst(Function<MatchResult, String> replacement) {
    return jdk().replaceFirst(replacement);
  }

  public Stream<MatchResult> results() {
    return jdk().results();
  }

  public Matcher region(int start, int end) {
    jdk().region(start, end);
    return this;
  }

  public int regionStart() {
    return jdk().regionStart();
  }

  public int regionEnd() {
    return jdk().regionEnd();
  }

  public boolean hasTransparentBounds() {
    return jdk().hasTransparentBounds();
  }

  public Matcher useTransparentBounds(boolean enabled) {
    jdk().useTransparentBounds(enabled);
    return this;
  }

  public boolean hasAnchoringBounds() {
    return jdk().hasAnchoringBounds();
  }

  public Matcher useAnchoringBounds(boolean enabled) {
    jdk().useAnchoringBounds(enabled);
    return this;
  }

  public boolean hitEnd() {
    return jdk().hitEnd();
  }

  public boolean requireEnd() {
    return jdk().requireEnd();
  }

  @Override
  public String toString() {
    return jdk().toString();
  }
}
