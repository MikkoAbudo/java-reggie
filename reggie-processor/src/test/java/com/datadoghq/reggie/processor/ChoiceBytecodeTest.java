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
package com.datadoghq.reggie.processor;

import static org.junit.jupiter.api.Assertions.*;

import com.datadoghq.reggie.Reggie;
import com.datadoghq.reggie.ReggieOption;
import com.datadoghq.reggie.ReggiePatterns;
import com.datadoghq.reggie.annotations.RegexPattern;
import com.datadoghq.reggie.runtime.CompiledRegex;
import com.datadoghq.reggie.runtime.ReggieMatcher;
import org.junit.jupiter.api.Test;

public class ChoiceBytecodeTest {
  public abstract static class Patterns implements ReggiePatterns {
    @RegexPattern(value = "(abc)\\100", options = ReggieOption.PCRE)
    public abstract ReggieMatcher octal();

    @RegexPattern(value = "(?<=a+)(?=(b))\\1", options = ReggieOption.BYTECODE)
    public abstract ReggieMatcher behind();

    @RegexPattern("(?+1)(a)")
    public abstract ReggieMatcher forward();

    @RegexPattern(value = "([a-z]+):(\\d+)", options = ReggieOption.BYTECODE)
    public abstract ReggieMatcher pair();
  }

  @Test
  void compiledMethods() {
    var patterns = Reggie.patterns(Patterns.class);
    assertTrue(assertInstanceOf(CompiledRegex.class, patterns.octal()).matches("abc@"));
    assertEquals(
        "b", assertInstanceOf(CompiledRegex.class, patterns.behind()).findMatch("aab").group(1));
    assertTrue(assertInstanceOf(CompiledRegex.class, patterns.forward()).matches("aa"));
  }

  @Test
  void cutsChangeWhichAlternativesCanRun() {
    assertFalse(Reggie.compile("a(*PRUNE)b|ac").matches("ac"));
    assertTrue(Reggie.compile("a(*THEN)b|ac").matches("ac"));
    assertEquals(2, Reggie.compile("ab(*SKIP)(*F)|b").findMatch("abb").start());
    assertEquals(1, Reggie.compile("a(*MARK:x)b(*SKIP:x)(*F)|b").findMatch("ab").start());
    assertTrue(Reggie.compile("ab(*SKIP:missing)(*F)|ab").matches("ab"));
  }

  @Test
  void greedyCaptures() {
    var pair = assertInstanceOf(CompiledRegex.class, Reggie.patterns(Patterns.class).pair());
    assertEquals("123", pair.match("abc:123").group(2));
    assertFalse(pair.matches("abc:123x"));
  }
}
