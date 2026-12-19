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

import jdk.incubator.vector.ByteVector;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/** Loaded only when the application resolves jdk.incubator.vector. */
final class Latin1Vector {
  private static final VectorSpecies<Byte> SPECIES = ByteVector.SPECIES_PREFERRED;

  private Latin1Vector() {}

  static int findRange(byte[] bytes, int start, int end, byte low, byte high, boolean negated) {
    int limit = start + SPECIES.loopBound(end - start);
    int i = start;
    for (; i < limit; i += SPECIES.length()) {
      // Unsigned (x - low) <= (high - low) works across the signed-byte boundary.
      var chunk = ByteVector.fromArray(SPECIES, bytes, i);
      var inRange = chunk.sub(low).compare(VectorOperators.UNSIGNED_LE, (byte) (high - low));
      var hits = negated ? inRange.not() : inRange;
      if (hits.anyTrue()) return i + hits.firstTrue();
    }
    for (; i < end; i++) {
      int b = bytes[i] & 255;
      if ((b >= (low & 255) && b <= (high & 255)) != negated) return i;
    }
    return -1;
  }

  static int findHex(byte[] bytes, int start, int end) {
    int limit = start + SPECIES.loopBound(end - start);
    int i = start;
    for (; i < limit; i += SPECIES.length()) {
      var chunk = ByteVector.fromArray(SPECIES, bytes, i);
      var digits = chunk.sub((byte) '0').compare(VectorOperators.UNSIGNED_LE, (byte) 9);
      var letters =
          chunk.or((byte) 0x20).sub((byte) 'a').compare(VectorOperators.UNSIGNED_LE, (byte) 5);
      var hits = digits.or(letters);
      if (hits.anyTrue()) return i + hits.firstTrue();
    }
    return SWARUtils.findFirstHexDigitScalar(bytes, i, end);
  }
}
