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

import com.datadoghq.reggie.runtime.CompiledRegex.Operation;
import java.util.Arrays;
import java.util.Objects;

/**
 * Mutable storage for one matcher. Only choices and call returns store resume labels; the generated
 * method contains the matching instructions and all forward branches.
 */
public final class RegexFrame extends RegexInput {
  private static final int MARK = -1, PRUNE = -2, SKIP = -3, THEN = -4, COMMIT = -5, BRANCH = -6;
  private final int groups;
  private int[] slots;
  private Choice choices;
  private AtomicCaptures committed;
  private Scope scope;
  private int nextStart;
  private boolean full;
  private final CompiledRegex regex;

  private record Choice(
      int target,
      int branch,
      String name,
      int position,
      int[] slots,
      Scope scope,
      int low,
      int high,
      Choice next) {}

  private record Scope(
      int target,
      int group,
      int position,
      int[] slots,
      int low,
      int high,
      Choice before,
      Scope parent) {}

  RegexFrame(CompiledRegex regex, int size) {
    this.regex = regex;
    groups = regex.groupCount() + 1;
    slots = new int[size];
    slots[0] = -1;
  }

  /** Replace the previous captures and start a new search with fresh step limits. */
  public RegexFrame run(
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
    resetInput(input, from, to, previous, transparent, anchoring);
    full = op == Operation.MATCH;
    try {
      search(start, op == Operation.FIND);
      return this;
    } finally {
      choices = null;
      scope = null;
      this.input = null;
      committed = null;
    }
  }

  private void search(int start, boolean find) {
    for (int i = start; i <= to; i = nextStart) {
      if (find && regex.firstChars != null && to - i >= 64 && input instanceof String text) {
        i = SWARHelper.findNextInRanges(text, i, to, regex.firstChars);
        if (i < 0) break;
      }
      beginAttempt();
      pos = i;
      nextStart = i + 1;
      low = from;
      high = to;
      Arrays.fill(slots, -1);
      if (committed != null) committed.restore(slots);
      slots[0] = i;
      boolean found = regex.execute(this);
      choices = null;
      scope = null;
      if (found) {
        slots[1] = pos;
        return;
      }
      if (!find || nextStart < 0) break;
    }
    if (find) hitEnd = true;
    slots[0] = -1;
  }

  public boolean matched() {
    return slots[0] >= 0;
  }

  public int start(int group) {
    return slots[2 * group];
  }

  public int end(int group) {
    return slots[2 * group + 1];
  }

  int[] captures() {
    return slots;
  }

  public boolean accept() {
    return !full || pos == to;
  }

  public void resetStart() {
    slots[0] = pos;
  }

  public void open(int group) {
    slots[2 * groups + group] = pos;
  }

  public void close(int group) {
    slots[2 * group] = slots[2 * groups + group];
    slots[2 * group + 1] = pos;
  }

  public boolean captured(int group) {
    return group < groups && end(group) >= 0;
  }

  public boolean backref(int group, int flags) {
    return captured(group) && compareSpan(start(group), end(group), flags);
  }

  public void save(int target, int branch) {
    choices =
        new Choice(
            target,
            branch,
            null,
            pos,
            target < 0 ? null : slots.clone(),
            scope,
            low,
            high,
            choices);
  }

  public void branch(int id) {
    save(BRANCH, id);
  }

  public void mark(String name) {
    choices = new Choice(MARK, 0, name, pos, null, scope, low, high, choices);
  }

  public void prune() {
    save(PRUNE, 0);
  }

  public void commit() {
    save(COMMIT, 0);
  }

  public void then(int branch) {
    save(THEN, branch);
  }

  public void skip(String name) {
    int destination = pos;
    if (!name.isEmpty()) {
      Choice m = choices;
      while (m != null && !name.equals(m.name)) {
        tick();
        m = m.next;
      }
      if (m == null) return;
      destination = m.position;
    }
    choices = new Choice(SKIP, 0, null, destination, null, scope, low, high, choices);
  }

  /** A cut acts only after all choices to its right have failed. */
  public int retry() {
    while (choices != null) {
      tick();
      Choice c = choices;
      choices = c.next;
      switch (c.target) {
        case MARK, BRANCH -> {
          continue;
        }
        case THEN -> {
          if (c.branch == 0) return -1;
          while (choices != null && choices.branch != c.branch) {
            tick();
            choices = choices.next;
          }
        }
        case COMMIT -> {
          nextStart = -1;
          return -1;
        }
        case SKIP -> {
          nextStart = Math.max(nextStart, c.position);
          return -1;
        }
        case PRUNE -> {
          return -1;
        }
        default -> {
          slots = c.slots;
          if (committed != null) committed.restore(slots);
          scope = c.scope;
          pos = c.position;
          low = c.low;
          high = c.high;
          return c.target;
        }
      }
    }
    return -1;
  }

  public void initLoop(int slot) {
    slots[slot] = 0;
    slots[slot + 1] = -1;
  }

  /** Java loops with alternative group bodies exit after an empty iteration even below min. */
  public boolean repeatGroup(int slot, int min, int max, boolean greedy, int resume) {
    if (slots[slot + 1] == pos) {
      tick();
      return false;
    }
    return repeat(slot, min, max, greedy, resume);
  }

  public boolean repeat(int slot, int min, int max, boolean greedy, int resume) {
    tick();
    int count = slots[slot];
    if (count == max || count >= min && slots[slot + 1] == pos) return false;
    if (count >= min && greedy) save(resume, 0);
    slots[slot]++;
    slots[slot + 1] = pos;
    if (count >= min && !greedy) {
      save(resume, 0);
      return false;
    }
    return true;
  }

  public void enter() {
    scope = new Scope(-1, -1, pos, null, low, high, choices, scope);
  }

  /** Java keeps captures from a completed atomic body even if an outer branch fails. */
  public void commitCaptures(int first, int limit) {
    if (committed == null) committed = new AtomicCaptures(groups);
    committed.save(slots, first, limit);
  }

  public void atomicEnd() {
    choices = scope.before;
    scope = scope.parent;
  }

  public void assertion(int otherwise, boolean negative) {
    save(otherwise, 0);
    enter();
    if (transparent) {
      low = 0;
      high = input.length();
    }
    if (negative && pos == high) requireEnd = true;
  }

  public void behind(int retry) {
    if (pos > low) {
      int current = pos;
      pos -= Character.charCount(Character.codePointBefore(input, pos));
      if (pos >= low) save(retry, 0);
      pos = current;
    }
  }

  public boolean assertionEnd(boolean behind) {
    if (behind && pos != scope.position) return false;
    pos = scope.position;
    low = scope.low;
    high = scope.high;
    choices = scope.before.next;
    scope = scope.parent;
    return true;
  }

  public boolean call(int target, int group) {
    tick();
    for (Scope s = scope; s != null && s.position == pos; s = s.parent)
      if (s.group == group) return false;
    scope = new Scope(target, group, pos, slots.clone(), low, high, choices, scope);
    return true;
  }

  public int returnToCaller() {
    int target = scope.target;
    slots = scope.slots.clone();
    scope = scope.parent;
    return target;
  }
}
