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
package com.datadoghq.reggie.codegen.ast;

/** Operations that need the generated matcher's search position or choice stack. */
public record CompiledAtom(Kind kind, String value, int flags) implements RegexNode {
  public enum Kind {
    MARK,
    PRUNE,
    SKIP,
    THEN,
    FAIL,
    COMMIT,
    GRAPHEME,
    BOUNDARY,
    PREVIOUS,
    WORD,
    NON_WORD,
    CLASS,
    POINT,
    START,
    END,
    FINAL_END
  }

  @Override
  public <T> T accept(RegexVisitor<T> visitor) {
    throw new UnsupportedOperationException(kind + " needs the bytecode matcher");
  }
}
