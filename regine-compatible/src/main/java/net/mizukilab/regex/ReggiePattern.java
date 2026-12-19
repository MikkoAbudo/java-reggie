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

import com.datadoghq.reggie.runtime.RuntimeCompiler;
import java.io.Serial;

/**
 * Compiles a Java expression into JVM bytecode. Compilation errors never select another matcher.
 */
public final class ReggiePattern extends Pattern {
  private static final long serialVersionUID = 1L;
  private final int sourceFlags;

  private ReggiePattern(java.util.regex.Pattern syntax, int flags) {
    super(syntax, RuntimeCompiler.compileJavaBytecode(syntax.pattern(), flags));
    sourceFlags = flags;
  }

  public static ReggiePattern compile(String regex) {
    return compile(regex, 0);
  }

  public static ReggiePattern compile(String regex, int flags) {
    return new ReggiePattern(java.util.regex.Pattern.compile(regex, flags), flags);
  }

  public static boolean matches(String regex, CharSequence input) {
    return compile(regex).matcher(input).matches();
  }

  @Override
  public Matcher matcher(CharSequence input) {
    return new ReggieMatcher(this, input);
  }

  @Serial
  private Object readResolve() {
    return compile(pattern(), sourceFlags);
  }
}
