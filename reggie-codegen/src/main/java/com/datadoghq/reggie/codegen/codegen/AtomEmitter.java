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
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.Label;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

/** Emits calls to individual cursor operations. A failed test jumps to the shared retry label. */
final class AtomEmitter {
  static final Type FRAME = Type.getObjectType("com/datadoghq/reggie/runtime/RegexFrame");
  private final GeneratorAdapter code;
  private final Label failed;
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
        else
          test(
              "boolean ranges(String,boolean)",
              ranges.computeIfAbsent(atom, a -> CodePointRanges.compile(a.value(), a.flags())),
              false);
      }
    }
  }
}
