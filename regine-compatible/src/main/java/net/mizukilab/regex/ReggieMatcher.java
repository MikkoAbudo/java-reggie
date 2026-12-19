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

import com.datadoghq.reggie.runtime.MatchResult;
import java.util.Objects;

/**
 * Runs ordinary searches and capture reads on Reggie. On first use of a JDK-only operation, restore
 * the current match and continue on the same JDK matcher, including on subsequent resets.
 */
final class ReggieMatcher extends Matcher {
  private static final int INITIAL = -2, FULL = -1;
  private final ReggiePattern compiled;
  private String input;
  private MatchResult current;
  // A nonnegative value is the offset passed to find. A miss invalidates groups but the
  // JDK still uses the previous successful end for the next search.
  private int lastSuccess = INITIAL;
  private int attempt = INITIAL;
  private java.util.regex.Matcher delegate;

  ReggieMatcher(ReggiePattern pattern, String input) {
    super(pattern);
    compiled = pattern;
    this.input = input;
  }

  @Override
  java.util.regex.Matcher jdk() {
    if (delegate != null) return delegate;
    var matcher = compiled.jdk.matcher(input);
    if (lastSuccess == FULL) matcher.matches();
    else if (lastSuccess >= 0) matcher.find(lastSuccess);
    if (current == null && attempt != INITIAL) {
      if (attempt == FULL) matcher.matches();
      else if (lastSuccess == INITIAL) matcher.find(attempt);
      else matcher.find();
    }
    delegate = matcher;
    input = null;
    current = null;
    return matcher;
  }

  @Override
  public boolean matches() {
    if (delegate != null) return delegate.matches();
    attempt = FULL;
    current = compiled.engine.match(input);
    if (current == null) return false;
    lastSuccess = FULL;
    return true;
  }

  @Override
  public boolean find() {
    if (delegate != null) return delegate.find();
    if (current == null) return attempt == INITIAL ? search(0) : jdk().find();
    int start = current.end();
    if (current.start() == start) {
      if (start == input.length()) return jdk().find();
      start++;
    }
    return search(start);
  }

  @Override
  public boolean find(int start) {
    if (delegate != null) return delegate.find(start);
    if (start < 0 || start > input.length())
      throw new IndexOutOfBoundsException("Illegal start index");
    lastSuccess = INITIAL;
    return search(start);
  }

  private boolean search(int start) {
    attempt = start;
    current = compiled.engine.findMatchFrom(input, start);
    if (current == null) return false;
    lastSuccess = start;
    return true;
  }

  @Override
  public Matcher reset() {
    if (delegate != null) return super.reset();
    attempt = lastSuccess = INITIAL;
    current = null;
    return this;
  }

  @Override
  public Matcher reset(CharSequence input) {
    Objects.requireNonNull(input);
    if (delegate != null || !ReggiePattern.supportsInput(input)) return super.reset(input);
    this.input = (String) input;
    return reset();
  }

  @Override
  public int groupCount() {
    return delegate == null ? compiled.groupCount : delegate.groupCount();
  }

  @Override
  public boolean hasMatch() {
    return delegate == null ? current != null : delegate.hasMatch();
  }

  private MatchResult capture() {
    if (current == null) throw new IllegalStateException("No match found");
    return current;
  }

  @Override
  public int start() {
    return delegate == null ? capture().start() : delegate.start();
  }

  @Override
  public int start(int group) {
    return delegate == null ? capture().start(group) : delegate.start(group);
  }

  @Override
  public int end() {
    return delegate == null ? capture().end() : delegate.end();
  }

  @Override
  public int end(int group) {
    return delegate == null ? capture().end(group) : delegate.end(group);
  }

  @Override
  public String group() {
    return delegate == null ? capture().group() : delegate.group();
  }

  @Override
  public String group(int group) {
    return delegate == null ? capture().group(group) : delegate.group(group);
  }
}
