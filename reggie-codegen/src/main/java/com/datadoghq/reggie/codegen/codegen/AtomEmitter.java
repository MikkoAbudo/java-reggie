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
package com.datadoghq.reggie.codegen.codegen;

import static org.objectweb.asm.Opcodes.*;

import com.datadoghq.reggie.codegen.ast.*;
import com.datadoghq.reggie.codegen.automaton.CharSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.objectweb.asm.Label;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

/** Emits calls to individual cursor operations. A failed test jumps to the shared retry label. */
final class AtomEmitter {
  static final Type FRAME = Type.getObjectType("com/datadoghq/reggie/runtime/RegexFrame");
  private final GeneratorAdapter code;
  private final Label failed;
  boolean hasCuts;
  private final Map<CompiledAtom, String> ranges = new HashMap<>();

  AtomEmitter(GeneratorAdapter code, Label failed) {
    this.code = code;
    this.failed = failed;
  }

  void emit(String signature, Object... args) {
    code.loadArg(0);
    for (Object arg : args) {
      if (arg instanceof Integer n) BytecodeUtil.pushInt(code, n);
      else if (arg instanceof Boolean b) code.push(b);
      else code.push((String) arg);
    }
    code.invokeVirtual(FRAME, Method.getMethod(signature));
  }

  void test(String signature, Object... args) {
    emit(signature, args);
    code.ifZCmp(GeneratorAdapter.EQ, failed);
  }

  void anchor(AnchorNode a) {
    int flags = a.multiline ? java.util.regex.Pattern.MULTILINE : 0;
    switch (a.type) {
      case STRING_START, START -> test("boolean beginning(int)", flags);
      case STRING_END, END -> test("boolean ending(int)", flags);
      case STRING_END_ABSOLUTE -> test("boolean absoluteEnd()");
      case WORD_BOUNDARY, NON_WORD_BOUNDARY ->
          test("boolean boundary(boolean,int)", a.type == AnchorNode.Type.WORD_BOUNDARY, 0);
      case RESET_MATCH -> emit("void resetStart()");
    }
  }

  void special(CompiledAtom atom, int branch) {
    int flags = atom.flags();
    String value = atom.value();
    switch (atom.kind()) {
      case COMMIT, PRUNE, SKIP, THEN -> hasCuts = true;
      default -> {}
    }
    switch (atom.kind()) {
      case MARK -> emit("void mark(String)", value);
      case COMMIT -> emit("void commit()");
      case PRUNE -> emit("void prune()");
      case SKIP -> emit("void skip(String)", value);
      case THEN -> emit("void then(int)", branch);
      case FAIL -> code.goTo(failed);
      case WORD, NON_WORD ->
          test("boolean boundary(boolean,int)", atom.kind() == CompiledAtom.Kind.WORD, flags);
      case GRAPHEME, BOUNDARY ->
          test("boolean grapheme(boolean)", atom.kind() == CompiledAtom.Kind.BOUNDARY);
      case PREVIOUS -> test("boolean previous()");
      case START -> test("boolean beginning(int)", flags);
      case END -> test("boolean ending(int)", flags);
      case FINAL_END -> test("boolean ending(int)", flags & ~java.util.regex.Pattern.MULTILINE);
      case POINT -> test("boolean point(int,int)", value.codePointAt(0), flags);
      case CLASS -> {
        if (value.equals(".")) test("boolean dot(int)", flags);
        else test("boolean ranges(String,boolean)", intervals(atom), false);
      }
    }
  }

  private String intervals(CompiledAtom atom) {
    return ranges.computeIfAbsent(atom, a -> CodePointRanges.compile(a.value(), a.flags()));
  }

  /** Use only small sets that consume exactly one UTF-16 unit. */
  CharSet simpleSet(RegexNode node) {
    if (node instanceof LiteralNode l && l.ch < 256) return CharSet.of(l.ch);
    if (node instanceof CharClassNode c
        && !c.negated
        && !c.chars.isEmpty()
        && c.chars.getRanges().size() <= 4
        && c.chars.getRanges().getLast().end < 256) return c.chars;
    if (!(node instanceof CompiledAtom a)) return null;
    if (a.kind() == CompiledAtom.Kind.POINT) {
      int cp = a.value().codePointAt(0);
      if (cp >= 128) return null;
      if ((a.flags() & Pattern.CASE_INSENSITIVE) == 0) return CharSet.of((char) cp);
      if ((a.flags() & (Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS)) != 0) return null;
      return CharSet.of(Character.toUpperCase((char) cp))
          .union(CharSet.of(Character.toLowerCase((char) cp)));
    }
    if (a.kind() != CompiledAtom.Kind.CLASS || a.value().equals(".")) return null;
    String encoded = intervals(a);
    if (encoded.isEmpty() || encoded.length() > 16) return null;
    var parts = new ArrayList<CharSet.Range>();
    for (int i = 0; i < encoded.length(); i += 4) {
      if (encoded.charAt(i + 2) != 0 || encoded.charAt(i + 3) >= 256) return null;
      parts.add(new CharSet.Range(encoded.charAt(i + 1), encoded.charAt(i + 3)));
    }
    return CharSet.fromRanges(parts);
  }

  static String bounds(CharSet chars) {
    StringBuilder bounds = new StringBuilder();
    for (var range : chars.getRanges()) bounds.append(range.start).append(range.end);
    return bounds.toString();
  }

  /** Emit comparisons against constants, not a range table lookup per character. */
  void scan(CharSet chars, int min, int max) {
    int count = code.newLocal(Type.INT_TYPE), ch = code.newLocal(Type.INT_TYPE);
    Label consume = new Label(), stop = new Label();
    if (max < 0 || max >= 64) {
      emit("int scanBlocks(String,int)", bounds(chars), max);
    } else code.push(0);
    code.storeLocal(count);
    Label loop = code.mark();
    if (max >= 0) {
      code.loadLocal(count);
      BytecodeUtil.pushInt(code, max);
      code.ifICmp(GeneratorAdapter.GE, stop);
    }
    emit("int scanChar()");
    code.storeLocal(ch);
    for (var range : chars.getRanges()) {
      code.loadLocal(ch);
      BytecodeUtil.pushInt(code, range.start);
      if (range.start == range.end) code.ifICmp(GeneratorAdapter.EQ, consume);
      else {
        code.ifICmp(GeneratorAdapter.LT, stop);
        code.loadLocal(ch);
        BytecodeUtil.pushInt(code, range.end);
        code.ifICmp(GeneratorAdapter.LE, consume);
      }
    }
    code.goTo(stop);
    code.mark(consume);
    emit("void advanceChar()");
    code.iinc(count, 1);
    code.goTo(loop);
    code.mark(stop);
    if (min > 0) {
      code.loadLocal(count);
      BytecodeUtil.pushInt(code, min);
      code.ifICmp(GeneratorAdapter.LT, failed);
    }
  }
}
