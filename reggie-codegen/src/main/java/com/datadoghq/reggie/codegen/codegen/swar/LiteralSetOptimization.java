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

/**
 * SWAR optimization for finding any of a small set of literal characters. Example patterns: [.,;:],
 * [+-], stopping characters
 */
public class LiteralSetOptimization extends MultiRangeOptimization {
  private final char[] literals;

  public LiteralSetOptimization(char[] literals) {
    super(pairs(literals));
    this.literals = literals;
  }

  private static char[] pairs(char[] literals) {
    if (literals.length == 0 || literals.length > 4)
      throw new IllegalArgumentException("Literal set must contain 1-4 characters");
    char[] bounds = new char[2 * literals.length];
    for (int i = 0; i < literals.length; i++) bounds[2 * i] = bounds[2 * i + 1] = literals[i];
    return bounds;
  }

  @Override
  public double estimateSpeedup(int expectedStringLength) {
    // Small literal set: SWAR gives 3-5x for very sparse matches
    return expectedStringLength > 100 ? 4.0 : 2.0;
  }

  public char[] getLiterals() {
    return literals;
  }
}
