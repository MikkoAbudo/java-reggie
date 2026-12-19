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

import com.datadoghq.reggie.UnsupportedPatternException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.regex.PatternSyntaxException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PatternTest {
  @Test
  void publicApiMatchesJava21() throws ReflectiveOperationException {
    checkApi(java.util.regex.Pattern.class, Pattern.class);
    checkApi(java.util.regex.Matcher.class, Matcher.class);
  }

  private static void checkApi(Class<?> jdk, Class<?> replacement)
      throws ReflectiveOperationException {
    for (var field : jdk.getFields())
      assertEquals(field.get(null), replacement.getField(field.getName()).get(null));
    for (Method method : jdk.getDeclaredMethods()) {
      if (!Modifier.isPublic(method.getModifiers())) continue;
      Class<?>[] params = method.getParameterTypes();
      for (int i = 0; i < params.length; i++) params[i] = substitute(params[i]);
      Method actual = replacement.getMethod(method.getName(), params);
      assertEquals(
          Modifier.isStatic(method.getModifiers()),
          Modifier.isStatic(actual.getModifiers()),
          method.toString());
      assertEquals(substitute(method.getReturnType()), actual.getReturnType(), method.toString());
    }
  }

  private static Class<?> substitute(Class<?> type) {
    if (type == java.util.regex.Pattern.class) return Pattern.class;
    if (type == java.util.regex.Matcher.class) return Matcher.class;
    return type;
  }

  @Test
  void supportsJdkFlagsAndErrors() {
    assertInstanceOf(ReggiePattern.class, Pattern.compile("abc", Pattern.CASE_INSENSITIVE));
    assertTrue(Pattern.matches("a+", "aaa"));
    assertTrue(Pattern.compile("a.b", Pattern.LITERAL).matcher("a.b").matches());
    assertFalse(Pattern.compile(Pattern.quote("a.b")).matcher("acb").matches());
    assertThrows(PatternSyntaxException.class, () -> Pattern.compile("(?R)"));
    assertThrows(IllegalArgumentException.class, () -> Pattern.compile("x", -1));
    assertThrows(NullPointerException.class, () -> Pattern.compile(null));
    assertTrue(ReggiePattern.compile("\\X").matcher("😀").matches());
    assertThrows(UnsupportedPatternException.class, () -> Pattern.compile("é", Pattern.CANON_EQ));
  }

  @Test
  void javaOnlyPatternsKeepTheirOriginalFlagsAndSyntax() {
    Pattern comments = Pattern.compile("a # ignore", Pattern.COMMENTS);
    assertInstanceOf(ReggiePattern.class, comments);
    assertTrue(comments.matcher("a").matches());
    assertEquals(Pattern.COMMENTS, comments.flags());
    assertEquals("a # ignore", comments.toString());
    assertTrue(Pattern.compile("\\G[a-z]").matcher("ab").find());
    assertTrue(Pattern.compile("(?<=a+)b").matcher("aab").find());
    assertTrue(Pattern.compile("\\X").matcher("a\u0301").matches());
    assertFalse(Pattern.compile("(?i)é").matcher("É").matches());
    assertTrue(
        Pattern.compile("k", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
            .matcher("K")
            .matches());
    assertTrue(Pattern.compile(".").matcher("😀").matches());
    assertTrue(Pattern.compile("\\uD83D\\uDE00+").matcher("😀😀").matches());
  }

  @Test
  void longLiteralFitsInOneGeneratedMethod() {
    String text = "ab".repeat(6000);
    assertTrue(Pattern.compile(text, Pattern.LITERAL).matcher(text).matches());
  }

  @Test
  void usesBytecodeForLiveInputsAndStatefulOperations() {
    var p = assertInstanceOf(ReggiePattern.class, Pattern.compile("(?<=x)(?<item>\\X)"));
    assertTrue(p.code.getClass().isHidden());
    var input = new StringBuilder("x😀xa");
    var m = assertInstanceOf(ReggieMatcher.class, p.matcher(input));
    m.region(1, 3).useTransparentBounds(true);
    assertTrue(m.find());
    assertEquals("😀", m.group("item"));
    assertEquals("x[😀]x[a]", m.replaceAll("[${item}]"));
    assertEquals(
        List.of("😀", "a"), m.reset().results().map(java.util.regex.MatchResult::group).toList());
    assertSame(p, m.pattern());
  }

  @Test
  void splittingAndPredicates() {
    Pattern comma = Pattern.compile(",");
    assertArrayEquals(new String[] {"a", "b"}, comma.split("a,b,"));
    assertArrayEquals(new String[] {"a", "b,"}, comma.split("a,b,", 2));
    assertArrayEquals(new String[] {"a", ",", "b"}, comma.splitWithDelimiters("a,b", -1));
    assertEquals(List.of("a", "b"), comma.splitAsStream("a,b,").toList());
    assertTrue(comma.asPredicate().test("a,b"));
    assertFalse(comma.asMatchPredicate().test("a,b"));
  }

  @Test
  void serializedPatternRebuildsBytecode() throws Exception {
    Pattern original = Pattern.compile("(?i)(?<word>abc)");
    var bytes = new ByteArrayOutputStream();
    try (var out = new ObjectOutputStream(bytes)) {
      out.writeObject(original);
    }
    try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      Pattern copy = (Pattern) in.readObject();
      assertEquals(original.getClass(), copy.getClass());
      assertEquals(original.flags(), copy.flags());
      assertEquals(original.namedGroups(), copy.namedGroups());
      assertTrue(copy.matcher("ABC").matches());
    }
  }

  @Test
  void sharedBackreferencePatternKeepsGroupsLocalToEachMatcher() {
    Pattern shared = ReggiePattern.compile("(\\d+)x\\1");
    IntStream.range(0, 300).parallel().forEach(i -> checkCapture(shared, i));
  }

  private static void checkCapture(Pattern pattern, int value) {
    Matcher m = pattern.matcher(value + "x" + value);
    assertTrue(m.matches());
    assertEquals(Integer.toString(value), m.group(1));
  }
}
