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
import jdk.incubator.vector.VectorMask;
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

  /** Return the first matching lane, or the start of the incomplete tail. */
  static int findRanges(byte[] bytes, int start, int end, char[] ranges) {
    int i = start;
    for (; i <= end - SPECIES.length(); i += SPECIES.length()) {
      var chunk = ByteVector.fromArray(SPECIES, bytes, i);
      var hits = VectorMask.fromLong(SPECIES, 0);
      for (int j = 0; j < ranges.length; j += 2) {
        byte low = (byte) ranges[j];
        hits =
            hits.or(
                chunk.sub(low).compare(VectorOperators.UNSIGNED_LE, (byte) (ranges[j + 1] - low)));
      }
      if (hits.anyTrue()) return i + hits.firstTrue();
    }
    return i;
  }

  static int scanRanges(StringView view, int start, int end, String bounds, boolean skipMatching) {
    if (!view.isLatin1()) return scanUtf16(view, start, end, bounds, skipMatching);
    int i = start;
    for (; i <= end - SPECIES.length(); i += SPECIES.length()) {
      var chunk = ByteVector.fromArray(SPECIES, view.bytes, view.getOffset() + i);
      var hits = VectorMask.fromLong(SPECIES, 0);
      for (int j = 0; j < bounds.length(); j += 2) {
        byte low = (byte) bounds.charAt(j);
        hits =
            hits.or(
                chunk
                    .sub(low)
                    .compare(VectorOperators.UNSIGNED_LE, (byte) (bounds.charAt(j + 1) - low)));
      }
      var stop = skipMatching ? hits.not() : hits;
      if (stop.anyTrue()) return i + stop.firstTrue();
    }
    return i;
  }

  private static final VectorSpecies<Short> UTF16 = SPECIES.withLanes(short.class);

  private static int scanUtf16(
      StringView view, int start, int end, String bounds, boolean skipMatching) {
    int i = start;
    for (; i <= end - UTF16.length(); i += UTF16.length()) {
      var chunk =
          ByteVector.fromArray(SPECIES, view.bytes, view.getOffset() + 2 * i).reinterpretAsShorts();
      var hits = VectorMask.fromLong(UTF16, 0);
      for (int j = 0; j < bounds.length(); j += 2) {
        short low = (short) bounds.charAt(j);
        hits =
            hits.or(
                chunk
                    .sub(low)
                    .compare(VectorOperators.UNSIGNED_LE, (short) (bounds.charAt(j + 1) - low)));
      }
      var stop = skipMatching ? hits.not() : hits;
      if (stop.anyTrue()) return i + stop.firstTrue();
    }
    return i;
  }

  static int findFirstOf(byte[] bytes, int start, int end, byte a, byte b, byte c, byte d) {
    int i = start;
    for (; i <= end - SPECIES.length(); i += SPECIES.length()) {
      var chunk = ByteVector.fromArray(SPECIES, bytes, i);
      var hits = chunk.eq(a).or(chunk.eq(b)).or(chunk.eq(c)).or(chunk.eq(d));
      if (hits.anyTrue()) return i + hits.firstTrue();
    }
    return i;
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
