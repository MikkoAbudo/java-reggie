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
import java.util.regex.MatchResult;

/** Captures remain valid after the matcher advances or the input changes. */
final class MatchSnapshot implements MatchResult {
  private final Map<String, Integer> names;
  private final int[] starts, ends;
  private final String[] groups;
  private final boolean present;

  MatchSnapshot(Matcher m, CharSequence input) {
    names = m.namedGroups();
    present = m.hasMatch();
    int n = m.groupCount() + 1;
    starts = new int[n];
    ends = new int[n];
    groups = new String[n];
    if (present)
      for (int i = 0; i < n; i++) {
        starts[i] = m.start(i);
        ends[i] = m.end(i);
        if (starts[i] >= 0) groups[i] = input.subSequence(starts[i], ends[i]).toString();
      }
  }

  @Override
  public Map<String, Integer> namedGroups() {
    return names;
  }

  @Override
  public boolean hasMatch() {
    return present;
  }

  @Override
  public int groupCount() {
    return groups.length - 1;
  }

  private void check() {
    if (!present) throw new IllegalStateException("No match found");
  }

  @Override
  public int start() {
    return start(0);
  }

  @Override
  public int start(int group) {
    check();
    return starts[group];
  }

  @Override
  public int end() {
    return end(0);
  }

  @Override
  public int end(int group) {
    check();
    return ends[group];
  }

  @Override
  public String group() {
    return group(0);
  }

  @Override
  public String group(int group) {
    check();
    return groups[group];
  }
}
