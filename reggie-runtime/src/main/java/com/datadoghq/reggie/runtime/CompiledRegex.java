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

import java.util.HashMap;
import java.util.Objects;

/**
 * Stateless parent for generated choice-point matchers. Every invocation owns its capture slots.
 */
public abstract class CompiledRegex extends ReggieMatcher {
  private final int groups, size;

  protected CompiledRegex(String pattern, int groups, int size) {
    super(pattern);
    this.groups = groups;
    this.size = size;
    markNativeRichApi();
  }

  protected final void named(String name, int group) {
    if (nameToIndex.isEmpty()) nameToIndex = new HashMap<>();
    nameToIndex.put(name, group);
  }

  @Override
  boolean embedsNameMap() {
    return true;
  }

  public final int groupCount() {
    return groups;
  }

  protected abstract boolean execute(RegexFrame frame);

  public enum Operation {
    MATCH,
    LOOKING_AT,
    FIND
  }

  public final RegexFrame run(
      CharSequence input,
      int from,
      int to,
      int start,
      int previous,
      boolean transparent,
      boolean anchoring,
      Operation op) {
    Objects.checkFromToIndex(from, to, input.length());
    Objects.checkFromToIndex(from, start, to);
    Objects.requireNonNull(op);
    var frame =
        new RegexFrame(
            input,
            from,
            to,
            previous,
            transparent,
            anchoring,
            op == Operation.MATCH,
            groups + 1,
            size);
    frame.search(this, start, op == Operation.FIND);
    return frame;
  }

  private MatchResult result(String input, int start, Operation op) {
    if (input == null || start > input.length()) return null;
    int offset = Math.max(0, start);
    var frame = run(input, 0, input.length(), offset, offset, false, true, op);
    return frame.matched() ? buildCaptureResult(input, frame.captures(), groups) : null;
  }

  @Override
  public final boolean matches(String input) {
    return match(input) != null;
  }

  @Override
  public final MatchResult match(String input) {
    return result(input, 0, Operation.MATCH);
  }

  @Override
  public final boolean find(String input) {
    return findFrom(input, 0) >= 0;
  }

  @Override
  public final int findFrom(String input, int start) {
    MatchResult m = findMatchFrom(input, start);
    return m == null ? -1 : m.start();
  }

  @Override
  public final MatchResult findMatch(String input) {
    return findMatchFrom(input, 0);
  }

  @Override
  public final MatchResult findMatchFrom(String input, int start) {
    return result(input, start, Operation.FIND);
  }
}
