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

import java.util.*;
import java.util.regex.MatchResult;

/** Advance lazily and reject changes to the matcher between results. */
final class MatchResults implements Iterator<MatchResult> {
  private final Matcher matcher;
  private int version = -1;
  private Boolean ready;

  MatchResults(Matcher matcher) {
    this.matcher = matcher;
  }

  @Override
  public boolean hasNext() {
    if (version >= 0 && version != matcher.changes) throw new ConcurrentModificationException();
    if (ready == null) {
      ready = matcher.find();
      version = matcher.changes;
    }
    return ready;
  }

  @Override
  public MatchResult next() {
    if (!hasNext()) throw new NoSuchElementException();
    ready = null;
    return matcher.toMatchResult();
  }
}
