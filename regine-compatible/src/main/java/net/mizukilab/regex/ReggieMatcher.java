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

/** Runs the generated method against the original input and region. */
final class ReggieMatcher extends Matcher {
  ReggieMatcher(ReggiePattern pattern, CharSequence input) {
    super(pattern, input);
  }

  @Override
  RegexFrame advance(Operation op, int start) {
    if (frame == null) frame = pattern().code.newFrame();
    return frame.run(
        input, from, to, start, previous < 0 ? start : previous, transparent, anchoring, op);
  }
}
