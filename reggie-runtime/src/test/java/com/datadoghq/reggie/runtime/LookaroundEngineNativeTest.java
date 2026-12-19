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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.datadoghq.reggie.Reggie;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The backtracker checks assertions on each branch and each iteration. */
public class LookaroundEngineNativeTest {
  static Stream<Arguments> b1PatternsAndInputs() {
    return Stream.of(
        // Simple positive lookahead gates a quantified match
        Arguments.of("(?:(?=\\d)\\d)+", ""),
        Arguments.of("(?:(?=\\d)\\d)+", "1"),
        Arguments.of("(?:(?=\\d)\\d)+", "123"),
        Arguments.of("(?:(?=\\d)\\d)+", "abc"),
        Arguments.of("(?:(?=\\d)\\d)+", "1b2"),
        // Lookahead inside a capturing group that is quantified
        Arguments.of("((?=\\w)\\w)+", ""),
        Arguments.of("((?=\\w)\\w)+", "a"),
        Arguments.of("((?=\\w)\\w)+", "abc"),
        Arguments.of("((?=\\w)\\w)+", "!"),
        // Lookahead at the start of a + repetition with a trailing fixed element
        Arguments.of("(?:(?=a)a)+b", "aab"),
        Arguments.of("(?:(?=a)a)+b", "ab"),
        Arguments.of("(?:(?=a)a)+b", "b"));
  }

  @ParameterizedTest(name = "[{index}] pat={0} in={1}")
  @MethodSource("b1PatternsAndInputs")
  void b1LookaheadInQuantifier_shouldBeNativeAndAgreeWithJdk(String pat, String in)
      throws Exception {
    ReggieMatcher reggie = Reggie.compile(pat);

    assertFalse(
        reggie instanceof JavaRegexFallbackMatcher,
        "B1: expected native matcher for lookahead-in-quantifier pattern: " + pat);

    Pattern jdk = Pattern.compile(pat);
    String ctx = "pat=" + pat + " in=" + in;
    assertEquals(jdk.matcher(in).find(), reggie.find(in), "find() " + ctx);
    assertEquals(jdk.matcher(in).matches(), reggie.matches(in), "matches() " + ctx);
  }

  // ---------------------------------------------------------------------------
  // B11: lookahead inside an alternation branch (OPTIMIZED_NFA_WITH_LOOKAROUND only)
  // FallbackPatternDetector.needsFallback fires only when strategy ==
  // OPTIMIZED_NFA_WITH_LOOKAROUND AND hasLookaheadInAlternation. Patterns must use
  // a complex assertion to force OPTIMIZED_NFA_WITH_LOOKAROUND (simple literal
  // lookaheads like (?=a) succeed in DFA construction and never reach this guard).
  // ---------------------------------------------------------------------------

  static Stream<Arguments> b11PatternsAndInputs() {
    return Stream.of(
        // Negative lookahead (complex → OPTIMIZED_NFA_WITH_LOOKAROUND) in branch 1
        Arguments.of("((?!.*[A-Z])a|b)", ""),
        Arguments.of("((?!.*[A-Z])a|b)", "a"),
        Arguments.of("((?!.*[A-Z])a|b)", "b"),
        Arguments.of("((?!.*[A-Z])a|b)", "A"),
        Arguments.of("((?!.*[A-Z])a|b)", "Ab"),
        // Complex lookahead in second branch
        Arguments.of("(a|(?!.*[A-Z])b)", ""),
        Arguments.of("(a|(?!.*[A-Z])b)", "a"),
        Arguments.of("(a|(?!.*[A-Z])b)", "b"),
        Arguments.of("(a|(?!.*[A-Z])b)", "B"),
        // Variable-width positive lookahead forces NFA path
        Arguments.of("((?=\\d+)x|y)", ""),
        Arguments.of("((?=\\d+)x|y)", "x"),
        Arguments.of("((?=\\d+)x|y)", "y"),
        Arguments.of("((?=\\d+)x|y)", "1x"),
        Arguments.of("((?=\\d+)x|y)", "12x"));
  }

  @ParameterizedTest(name = "[{index}] pat={0} in={1}")
  @MethodSource("b11PatternsAndInputs")
  void b11LookaheadInAlternation_shouldBeNativeAndAgreeWithJdk(String pat, String in)
      throws Exception {
    ReggieMatcher reggie = Reggie.compile(pat);

    assertFalse(
        reggie instanceof JavaRegexFallbackMatcher,
        "B11: expected native matcher for lookahead-in-alternation pattern: " + pat);

    Pattern jdk = Pattern.compile(pat);
    String ctx = "pat=" + pat + " in=" + in;
    assertEquals(jdk.matcher(in).find(), reggie.find(in), "find() " + ctx);
    assertEquals(jdk.matcher(in).matches(), reggie.matches(in), "matches() " + ctx);
  }

  @Test
  void lookaheadInQuantifier_basic() {
    ReggieMatcher m = Reggie.compile("(?:(?=\\d)\\d)+");
    assertTrue(m.find("123"), "(?:(?=\\d)\\d)+ must find match in '123'");
    assertEquals("123", m.findMatch("123").group(0));
    assertFalse(m.find("abc"), "(?:(?=\\d)\\d)+ must not match 'abc'");
  }

  @Test
  void lookaheadInQuantifier_onInput1() {
    ReggieMatcher m = Reggie.compile("(?:(?=\\d)\\d)+");
    assertTrue(m.find("1"), "(?:(?=\\d)\\d)+ on '1' must be true");
  }
}
