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

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.regex.MatchResult;
import org.junit.jupiter.api.Test;

class MatcherTest {
  @Test
  void captureLoop() {
    String regex = "(?<name>[a-z]+):(\\d+)(!)?";
    Pattern pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    Matcher m = pattern.matcher("Player:123 abc:6!");
    assertSame(pattern, m.pattern());
    assertFalse(m.hasMatch());
    assertEquals(3, m.groupCount());
    assertThrows(IllegalStateException.class, m::group);
    assertTrue(m.find());
    assertEquals("Player", m.group("name"));
    assertEquals("123", m.group(2));
    assertNull(m.group(3));
    assertEquals(-1, m.start(3));
    assertEquals(-1, m.end(3));
    assertEquals(0, m.start("name"));
    assertEquals(6, m.end("name"));
    assertThrows(IllegalArgumentException.class, () -> m.group("missing"));
    assertThrows(IndexOutOfBoundsException.class, () -> m.start(4));
    assertTrue(m.find());
    assertEquals("abc:6!", m.group());
    assertEquals(11, m.start());
    assertEquals(17, m.end());
    assertFalse(m.find());
    assertThrows(IllegalStateException.class, m::start);
    assertTrue(m.find(1));
    assertEquals(1, m.start());
    assertThrows(IndexOutOfBoundsException.class, () -> m.find(-1));
    assertTrue(m.reset("test:42").matches());
    assertEquals("test", m.group(1));
  }

  @Test
  void switchingPatternsKeepsSearchPositionAndSnapshot() {
    Matcher m = ReggiePattern.compile("(?<word>[a-z]+)").matcher("a ab xyz");
    assertTrue(m.find(1));
    MatchResult snapshot = m.toMatchResult();
    assertEquals(List.of("xyz"), m.results().map(MatchResult::group).toList());
    assertEquals("ab", snapshot.group("word"));
    assertEquals(2, snapshot.start());
    assertTrue(m.reset().lookingAt());
    assertEquals("a", m.group());
    Pattern next = Pattern.compile("a|b");
    assertSame(m, m.usePattern(next));
    assertSame(next, m.pattern());
    assertTrue(m.hasMatch());
    assertEquals(0, m.start());
    assertEquals(-1, m.start(0));
    assertNull(m.group());
    assertTrue(m.find());
    assertEquals(2, m.start());
    assertTrue(m.usePattern(Pattern.compile("\\Gb")).find());
    assertEquals(3, m.start());
    assertThrows(IllegalArgumentException.class, () -> m.usePattern(null));
  }

  @Test
  void switchingPatternsPreservesRegionAndAnchors() {
    var m = Pattern.compile("a").matcher("xaab").region(1, 3);
    assertTrue(m.find());
    m.usePattern(Pattern.compile("^a|\\G(?<=a)a|b"));
    assertTrue(m.find());
    assertEquals(2, m.start());
    assertFalse(m.find());
    assertTrue(m.lookingAt());
    assertEquals(1, m.start());
  }

  @Test
  void replacementKeepsPreviousMatchAndAppendPosition() {
    Matcher m = ReggiePattern.compile("(?<n>\\d+)").matcher("a1 b2!");
    var out = new StringBuilder();
    while (m.find()) m.appendReplacement(out, "[${n}]");
    assertEquals("a[1] b[2]!", m.appendTail(out).toString());
    var buffer = new StringBuffer();
    assertTrue(m.reset().find());
    m.appendReplacement(buffer, Matcher.quoteReplacement("$"));
    assertEquals("a$ b2!", m.appendTail(buffer).toString());
    assertEquals("a11 b22!", m.replaceAll("$1$1"));
    assertEquals("a_ b2!", m.replaceFirst("_"));
    assertEquals("a<1> b<2>!", m.replaceAll(r -> "<" + r.group() + ">"));
    assertEquals("a#1 b2!", m.replaceFirst(r -> "#" + r.group()));
  }

  @Test
  void liveCharSequenceAndBounds() {
    StringBuilder input = new StringBuilder("xa");
    Matcher m = Pattern.compile("a").matcher(input);
    input.setCharAt(1, 'b');
    assertFalse(m.find());
    Matcher region = Pattern.compile("(?<=x)a").matcher("xa").region(1, 2);
    assertEquals(1, region.regionStart());
    assertEquals(2, region.regionEnd());
    assertFalse(region.hasTransparentBounds());
    assertFalse(region.find());
    assertTrue(region.useTransparentBounds(true).find());
    assertEquals(1, region.start());
    assertTrue(region.hasAnchoringBounds());
    assertFalse(region.useAnchoringBounds(false).hasAnchoringBounds());
    assertTrue(region.find(0));
    assertEquals(0, region.regionStart());
  }

  @Test
  void matchesJdkAfterEmptyMatchesAndFailures() {
    for (String regex : List.of("", "^", "a*", "a$", "b", "(?=a)")) {
      var expected = java.util.regex.Pattern.compile(regex).matcher("aa");
      Matcher actual = ReggiePattern.compile(regex).matcher("aa");
      for (int i = 0; i < 5; i++) {
        assertEquals(expected.find(), actual.find(), regex);
        assertEquals(expected.hasMatch(), actual.hasMatch(), regex);
        if (expected.hasMatch()) assertEquals(expected.group(), actual.group(), regex);
      }
      assertEquals(expected.hitEnd(), actual.hitEnd());
      assertEquals(expected.requireEnd(), actual.requireEnd());
    }
  }

  @Test
  void restoresAFullMatchOrMissBeforeAdvancedOperations() {
    Matcher m = ReggiePattern.compile("a$").matcher("a");
    assertTrue(m.matches());
    assertTrue(m.requireEnd());
    assertTrue(m.hitEnd());
    assertEquals("a", m.group());
    Matcher miss = ReggiePattern.compile("a").matcher("a");
    assertFalse(miss.find(1));
    assertTrue(miss.find());
    Matcher after = ReggiePattern.compile("a").matcher("aa");
    assertTrue(after.find());
    assertFalse(after.matches());
    assertTrue(after.find());
    assertEquals(1, after.start());
  }
}
