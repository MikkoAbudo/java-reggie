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

/** Captures that survive retries outside an atomic group or a successful assertion body. */
final class AtomicCaptures {
  private final int[] spans;
  private final int[] changed;
  private int revision;

  AtomicCaptures(int groups) {
    spans = new int[2 * groups];
    changed = new int[groups];
  }

  // The opening-position slot of group zero is unused. Saving the revision there lets each
  // choice snapshot retain its own changes without walking all older choices on every commit.
  void save(int[] slots, int first, int limit) {
    slots[spans.length] = ++revision;
    System.arraycopy(slots, 2 * first, spans, 2 * first, 2 * (limit - first));
    java.util.Arrays.fill(changed, first, limit, revision);
  }

  void restore(int[] slots) {
    int previous = Math.max(0, slots[spans.length]);
    if (previous == revision) return;
    for (int group = 1; group < changed.length; group++)
      if (changed[group] > previous) {
        slots[2 * group] = spans[2 * group];
        slots[2 * group + 1] = spans[2 * group + 1];
      }
    slots[spans.length] = revision;
  }
}
