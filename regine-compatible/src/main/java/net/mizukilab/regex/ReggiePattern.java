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

import com.datadoghq.reggie.Reggie;
import com.datadoghq.reggie.UnsupportedPatternException;
import com.datadoghq.reggie.compat.JdkPatternCompatibility;
import com.datadoghq.reggie.runtime.PooledMatcher;
import java.io.Serial;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.regex.PatternSyntaxException;

/**
 * Compiles a JDK expression with Reggie. Unlike {@link Pattern#compile(String)}, explicit
 * compilation throws {@link UnsupportedPatternException} if Reggie cannot compile the expression.
 */
public final class ReggiePattern extends Pattern {
  private static final long serialVersionUID = 1L;
  // Inline case switches can also occur inside a scoped group, outside Pattern.flags().
  private static final java.util.regex.Pattern CASE_SWITCH =
      java.util.regex.Pattern.compile("\\(\\?[dmsuxU-]*i");
  private static final java.util.regex.Pattern UNICODE_SWITCH =
      java.util.regex.Pattern.compile("\\(\\?[dimsx-]*[uU]");
  private static final MethodHandle COMPILE;

  static {
    try {
      COMPILE =
          MethodHandles.lookup()
              .findStatic(
                  Reggie.class,
                  "compile",
                  MethodType.methodType(
                      com.datadoghq.reggie.runtime.ReggieMatcher.class, String.class, int.class));
    } catch (ReflectiveOperationException missing) {
      throw new ExceptionInInitializerError(missing);
    }
  }

  private final int sourceFlags;
  final int groupCount;
  // Mutable NFA instances must not be shared between concurrent callers of matcher().
  final transient PooledMatcher engine;

  ReggiePattern(java.util.regex.Pattern jdk, int flags) {
    super(jdk);
    sourceFlags = flags;
    groupCount = jdk.matcher("").groupCount();
    String regex = jdk.pattern();
    // A search offset cannot express \G after an empty match. Grapheme boundaries and
    // Unicode case folding likewise require the JDK's view of code points.
    if ((flags & LITERAL) == 0
        && (regex.contains("\\G")
            || regex.contains("\\b{g}")
            || needsJdkCaseFolding(regex, flags))) {
      throw new UnsupportedPatternException("Expression needs JDK boundary or case handling");
    }
    int mapped;
    try {
      mapped = JdkPatternCompatibility.toReggieFlags(regex, flags);
    } catch (IllegalArgumentException unsupported) {
      throw new UnsupportedPatternException(unsupported.getMessage(), unsupported);
    }
    try {
      engine = new PooledMatcher(MethodHandles.insertArguments(COMPILE, 0, regex, mapped));
    } catch (PatternSyntaxException unsupported) {
      throw new UnsupportedPatternException("JDK syntax not supported by Reggie", unsupported);
    }
  }

  private static boolean needsJdkCaseFolding(String regex, int flags) {
    if ((flags & CASE_INSENSITIVE) == 0 && !CASE_SWITCH.matcher(regex).find()) return false;
    // Escapes can introduce non-ASCII literals even in an ASCII source string.
    return (flags & (UNICODE_CASE | UNICODE_CHARACTER_CLASS)) != 0
        || UNICODE_SWITCH.matcher(regex).find()
        || regex.contains("\\u")
        || regex.contains("\\x")
        || regex.contains("\\N")
        || regex.contains("\\0")
        || regex.contains("\\p")
        || regex.contains("\\P")
        || regex.chars().anyMatch(c -> c > 127);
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

  // Reggie reads UTF-16 units. The JDK handles supplementary code points and live CharSequences.
  static boolean supportsInput(CharSequence input) {
    return input instanceof String s && s.codePointCount(0, s.length()) == s.length();
  }

  @Override
  public Matcher matcher(CharSequence input) {
    return supportsInput(input)
        ? new ReggieMatcher(this, (String) input)
        : new JdkMatcher(this, input);
  }

  @Serial
  private Object readResolve() {
    return compile(pattern(), sourceFlags);
  }
}
