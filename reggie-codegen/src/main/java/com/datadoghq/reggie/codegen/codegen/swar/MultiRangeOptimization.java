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
package com.datadoghq.reggie.codegen.codegen.swar;

import static org.objectweb.asm.Opcodes.*;

import org.objectweb.asm.MethodVisitor;

/**
 * SWAR optimization for finding a character in multiple disjoint ranges. Example patterns:
 * [a-zA-Z], [a-zA-Z0-9], [0-9a-zA-Z_]
 *
 * <p>Each pair of bounds is stored in the generated class as two UTF-16 units.
 */
public class MultiRangeOptimization extends SWAROptimization {
  private final char[] ranges; // Flattened [low1, high1, low2, high2, ...]

  public MultiRangeOptimization(char[] ranges) {
    if (ranges.length == 0 || ranges.length % 2 != 0) {
      throw new IllegalArgumentException("Ranges must contain [low, high] pairs");
    }
    this.ranges = ranges;
  }

  @Override
  public void generateFindNextBytecode(
      MethodVisitor mv, int inputVarSlot, int startVarSlot, int lenVarSlot) {
    emit(mv, inputVarSlot, startVarSlot, lenVarSlot, "java/lang/String");
  }

  @Override
  protected void generateFindNextBytecodeWithViewDirect(
      MethodVisitor mv, int viewVarSlot, int startVarSlot, int lenVarSlot) {
    emit(mv, viewVarSlot, startVarSlot, lenVarSlot, "com/datadoghq/reggie/runtime/StringView");
  }

  private void emit(MethodVisitor mv, int input, int start, int end, String type) {
    mv.visitVarInsn(ALOAD, input);
    mv.visitVarInsn(ILOAD, start);
    mv.visitVarInsn(ILOAD, end);
    mv.visitLdcInsn(new String(ranges));
    mv.visitMethodInsn(
        INVOKESTATIC,
        "com/datadoghq/reggie/runtime/SWARHelper",
        "findNextInRanges",
        "(L" + type + ";IILjava/lang/String;)I",
        false);
    mv.visitVarInsn(ISTORE, start);
  }

  @Override
  public double estimateSpeedup(int expectedStringLength) {
    // Multi-range: slightly less efficient than single range, but still 2-3x
    return expectedStringLength > 100 ? 2.5 : 1.5;
  }

  public char[] getRanges() {
    return ranges;
  }
}
