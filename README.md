# Reggie - Hybrid Compile-Time and Runtime Optimized Regex for Java

[![Java 21+](https://img.shields.io/badge/Java-21%2B-blue)](https://openjdk.org/)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![CI](https://github.com/DataDog/java-reggie/actions/workflows/ci.yml/badge.svg)](https://github.com/DataDog/java-reggie/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/DataDog/java-reggie/branch/main/graph/badge.svg)](https://codecov.io/gh/DataDog/java-reggie)
[![Coverage: 73%](https://img.shields.io/badge/Coverage-73%25-brightgreen)](doc/coverage-baseline.md)

Reggie is a high-performance Java regex library that provides **two complementary approaches** to pattern matching:

1. **Compile-Time Generation** - Zero runtime overhead via annotation processing
2. **Runtime Compilation** - Lazy bytecode generation with automatic caching

By default, both approaches analyze each pattern and choose among strategies including
DFA-backed (deterministic, longest-match), NFA/PikeVM-backed (Thompson construction, leftmost-first),
and bounded-backtracking bytecode. For regular patterns on the DFA and Thompson NFA paths,
one match or find call takes **linear time** in the input length. Backreferences, lookaround,
atomic groups, possessive quantifiers, conditionals and recursion may require backtracking.
The [Java 21 API](#java-21-pattern-and-matcher) emits JVM branches for alternatives, repetitions
and calls. Its backtracking is limited by step counts, not a linear-time bound. See [Known Limitations](#known-limitations).

## Table of Contents

- [Why Reggie?](#why-reggie)
- [Quick Start](#quick-start)
  - [Runtime API](#runtime-api-simplest)
  - [Java 21 Pattern and Matcher](#java-21-pattern-and-matcher)
  - [Compile-Time API](#compile-time-api-zero-overhead)
- [Performance](#performance)
- [Performance Tuning](#performance-tuning)
- [Installation](#installation)
- [Complete Usage Guide](#complete-usage-guide)
  - [Runtime Patterns](#runtime-patterns)
  - [Compile-Time Patterns](#compile-time-patterns)
  - [Choosing the Right Approach](#choosing-the-right-approach)
- [API Reference](#api-reference)
- [Supported Features](#supported-features)
- [How It Works](#how-it-works)
- [Project Structure](#project-structure)
- [Building from Source](#building-from-source)
- [Known Limitations](#known-limitations)
- [Contributing](#contributing)
- [License](#license)

## Why Reggie?

Traditional Java regex engines (like `java.util.regex.Pattern`) have several drawbacks:

- **Runtime compilation overhead**: Patterns must be compiled every time your application starts
- **Backtracking complexity**: Worst-case exponential time complexity (ReDoS vulnerabilities)
- **No compile-time validation**: Pattern errors only discovered at runtime
- **Interpreter overhead**: Pattern execution through a generic interpreter

Reggie solves these problems:

| Feature | JDK Pattern | Reggie (Compile-Time) | Reggie (Runtime) |
|---------|-------------|----------------------|------------------|
| **Compilation overhead** | Every startup | Zero (at build time) | First use only (~5-10ms) |
| **ReDoS protection** | ❌ No | ✅ Yes (linear or step-bounded²) | ✅ Yes (linear or step-bounded²) |
| **Error detection** | Runtime | **Compile time** | Runtime |
| **Performance** | Good | **Excellent (10-20x)** | **Excellent (10-20x)** |
| **JIT optimization** | Limited | **Maximum** | **Maximum** |
| **Dynamic patterns** | ✅ Yes | ❌ No | ✅ Yes |

## Quick Start

### Runtime API (Simplest)

No build configuration needed - just use it:

```java
import com.datadoghq.reggie.Reggie;
import com.datadoghq.reggie.runtime.ReggieMatcher;

public class Example {
    public static void main(String[] args) {
        // Compile pattern once (cached automatically)
        ReggieMatcher phone = Reggie.compile("\\d{3}-\\d{3}-\\d{4}");

        // Use it multiple times - fast!
        System.out.println(phone.matches("123-456-7890")); // true
        System.out.println(phone.matches("invalid"));       // false

        // Find in text
        System.out.println(phone.find("Call 123-456-7890"));  // true
        System.out.println(phone.findFrom("Call 123-456-7890", 0)); // 5
    }
}
```

**First-use latency**: ~5-10ms for pattern compilation, then <1µs cache lookup.

### Java 21 Pattern and Matcher

Use `implementation project(':regine-compatible')` in this Gradle build. In code that uses
`java.util.regex`, change the two imports and keep `MatchResult` and `PatternSyntaxException`
from the JDK:

```java
import net.mizukilab.regex.Pattern;
import net.mizukilab.regex.Matcher;

Pattern pattern = Pattern.compile("(?<name>[a-z]+):(\\d+)", Pattern.CASE_INSENSITIVE);
Matcher matcher = pattern.matcher("Player:123");
while (matcher.find()) {
    System.out.println(matcher.group("name") + " = " + matcher.group(2));
}
```

`Pattern.compile` and `ReggiePattern.compile` generate JVM bytecode. They never switch to a
JDK matcher on failure or when you use a region, a mutable `CharSequence`, supplementary
characters, replacements, streams or splits. Unsupported expressions fail at compile time.
Share patterns between threads, not matchers.

The compiler uses `java.util.regex` to check Java syntax and flags, obtain group names and
resolve character classes into code point ranges. It tests isolated code points for this step,
not your input. `usePattern` replaces the compiled expression without changing the input,
region or search position. The module does not retain a JDK pattern or matcher.

These are source-compatible types, not subclasses of the final JDK classes. Keep the original
imports at boundaries that require `java.util.regex.Pattern` or `java.util.regex.Matcher`.

### Compile-Time API (Zero Overhead)

Define patterns at compile time for maximum performance:

**Step 1**: Create a pattern provider class:

```java
// MyPatterns.java
import com.datadoghq.reggie.ReggiePatterns;
import com.datadoghq.reggie.annotations.RegexPattern;
import com.datadoghq.reggie.runtime.ReggieMatcher;

public abstract class MyPatterns implements ReggiePatterns {

    @RegexPattern("\\d{3}-\\d{3}-\\d{4}")
    public abstract ReggieMatcher phone();

    @RegexPattern("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
    public abstract ReggieMatcher email();

    @RegexPattern("\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b")
    public abstract ReggieMatcher ipv4();
}
```

**Step 2**: Use the patterns (implementation generated at compile time):

```java
import com.datadoghq.reggie.Reggie;

public class Example {
    public static void main(String[] args) {
        // Get pattern provider instance (generated implementation)
        MyPatterns patterns = Reggie.patterns(MyPatterns.class);

        // Use the matchers - zero overhead!
        System.out.println(patterns.phone().matches("123-456-7890"));  // true
        System.out.println(patterns.email().matches("user@example.com")); // true
        System.out.println(patterns.ipv4().matches("192.168.1.1"));      // true
    }
}
```

**First-use latency**: 0ms (compiled at build time).

## Performance

Reggie is faster than JDK's `Pattern` and RE2J on typical patterns because it compiles each pattern
to specialized bytecode instead of interpreting a generic instruction stream. We don't publish
specific speedup multipliers here: the only benchmark run on file predates the most recent
performance work (`6841723`, `5db1866`) and is not committed to this repo, so it cannot be trusted
as a current number. Run the command below to generate a report for your own JVM/hardware/patterns.

### Full Report

Run `./gradlew :reggie-benchmark:benchmarkAndReport` to generate a detailed HTML report comparing
Reggie, JDK `Pattern`, and RE2J across match/find/group-extraction/backreference/assertion/split
categories.

### Why So Fast?

1. **Zero initialization**: No `Pattern.compile()` overhead
2. **Specialized bytecode**: Each pattern gets custom-generated code, not a generic interpreter loop
3. **Maximum JIT optimization**: HotSpot can fully inline specialized matchers
4. **No interpreter**: Direct execution, no generic pattern interpreter
5. **Bounded matching cost**: for patterns without backreferences, lookaround, atomic groups,
   possessive quantifiers, conditionals or recursion, strategy selection picks a DFA,
   NFA/PikeVM, or bounded-backtracking bytecode strategy whose match or find call is O(n). Patterns
   with those features that no specialized strategy can run go to a memoized backtracker whose
   work is polynomial and capped by step budgets²

### Engine Comparison

| Feature | Reggie | JDK Pattern | RE2J |
|---------|--------|-------------|------|
| Time Complexity | O(n) per call for regular patterns³; not guaranteed otherwise²¹ | O(2^n) worst case | O(n) guaranteed |
| Implementation | JIT-compiled bytecode | Interpreted backtracking | NFA simulation |
| ReDoS Safe | ✅ Yes¹ ² ³ | ❌ No | ✅ Yes |
| Backreferences | ✅ Yes | ✅ Yes | ❌ No |
| Lookahead/Lookbehind | ✅ Yes | ✅ Yes | ❌ No |

¹ The linear bounds exclude the Java 21 API, control verbs and the `BYTECODE` and `PCRE`
options. Their generated code can backtrack and throws `MatchBudgetExceededException` if
it exceeds the step limit. In the separate Reggie API, `Reggie.compileAllowingFallback()` and
`ReggieOption.ALLOW_JDK_FALLBACK` are legacy names. They allow the same step-limited bytecode
compiler when a specialized strategy rejects a pattern. No option runs a JDK matcher on input.

² Patterns with backreferences, lookaround, atomic groups, possessive quantifiers, conditionals or
recursion that no linear strategy can run go to `BackrefBacktrackMatcher`, a backtracker memoized
on (state, position, referenced group spans, loop counters). Its work is polynomial in the input
length, not linear. Each match attempt stops after 2,000,000 steps
(`-Dreggie.countedloop.maxSteps`). The attempts of one find call share a second budget of
2,000,000 plus 16,384 per searched character (`-Dreggie.countedloop.stepsPerChar`), which counts
both steps and backreference characters compared. Both throw
`MatchBudgetExceededException`, so an adversarial input ends in bounded time with an exception
instead of a match result. RE2J accepts none of these
features. `ReDoSLinearityBenchmark` measures how find() time grows with input length for Reggie,
RE2J and java.util.regex.

³ The bound holds for one call. Iterating m matches over one input (`findAll`, repeated
`findFrom`) can cost O(n · m) on the DFA strategies; see
[doc/agents-fallback-and-limitations.md](doc/agents-fallback-and-limitations.md).

## Performance Tuning

### Optional: Zero-copy string access and SIMD

No JVM flags are required. For this source build, you can enable both optimizations with:

```bash
java -Dreggie.unsafe.enabled=true --add-modules=jdk.incubator.vector -jar your-app.jar
```

- `-Dreggie.unsafe.enabled=true` lets Reggie read the backing `byte[]` of a `String` using
  `sun.misc.Unsafe` on supported little-endian JVMs. It never writes to that array. If Unsafe
  is disabled or unavailable, Reggie tries the `--add-opens` option below, then uses `charAt`
  or a copy. `StringView.isZeroCopyAvailable()` reports whether direct access is available.
- `--add-modules=jdk.incubator.vector` enables vector scans for bytes, sets, ranges, complements
  and hex digits. The generated greedy loops and first-character filters can also compare
  Latin-1 ranges against UTF-16 strings using `ShortVector`. These paths use either zero-copy
  option, process blocks only for scans of at least 64 characters, and finish the tail with
  scalar comparisons. Mutable inputs stay on the `charAt` path.

In `FindOperationBenchmark.reggieDigitScanMiss`, a precompiled `(\d+)` searched 4,096 `x`
characters in 208 ns/op with both options, versus 1,454 ns/op with the previous `--add-opens`
implementation. With a final `7` appended, the times were 205 and 1,547 ns/op respectively.
These are JMH averages for this scan only (OpenJDK 21, Xeon E5-2698B v3, one thread, two forks,
three warmup and five measurement iterations of 500 ms each).

#### Zero-copy without Unsafe

**Gradle**:
```gradle
tasks.withType(JavaExec) {
    jvmArgs '--add-opens', 'java.base/java.lang=ALL-UNNAMED'
}

test {
    jvmArgs '--add-opens', 'java.base/java.lang=ALL-UNNAMED'
}
```

**Maven**:
```xml
<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-surefire-plugin</artifactId>
            <configuration>
                <argLine>--add-opens java.base/java.lang=ALL-UNNAMED</argLine>
            </configuration>
        </plugin>
    </plugins>
</build>
```

**Command Line**:
```bash
java --add-opens java.base/java.lang=ALL-UNNAMED -jar your-app.jar
```

**IDE (IntelliJ IDEA)**:
- Run → Edit Configurations
- Add to "VM options": `--add-opens java.base/java.lang=ALL-UNNAMED`

## Installation

### Gradle

Add to your `build.gradle`:

```gradle
repositories {
    mavenCentral() // or your repository
}

dependencies {
    // Reggie (runtime API + bundled annotation processor)
    implementation 'com.datadoghq:reggie:<version>'

    // Add for compile-time API (annotation processing)
    annotationProcessor 'com.datadoghq:reggie:<version>'
}

```

### Maven

Add to your `pom.xml`:

```xml
<dependencies>
    <!-- Reggie (runtime API + bundled annotation processor) -->
    <dependency>
        <groupId>com.datadoghq</groupId>
        <artifactId>reggie</artifactId>
        <version><!-- version --></version>
    </dependency>
</dependencies>
```

## Complete Usage Guide

### Runtime Patterns

The runtime API compiles patterns on-demand with automatic caching.

#### Basic Usage

```java
import com.datadoghq.reggie.Reggie;
import com.datadoghq.reggie.runtime.ReggieMatcher;

// Compile pattern (automatically cached)
ReggieMatcher matcher = Reggie.compile("\\d{3}-\\d{3}-\\d{4}");

// Test if entire string matches
boolean matches = matcher.matches("123-456-7890");  // true

// Find pattern anywhere in string
boolean found = matcher.find("Call 123-456-7890 now");  // true

// Find pattern starting at position
int position = matcher.findFrom("Multiple: 123-456-7890 and 999-888-7777", 0);
// Returns 10 (start of first match)
```

#### Cache Management

```java
// Automatic caching (pattern string is the key)
ReggieMatcher m1 = Reggie.compile("\\d+");
ReggieMatcher m2 = Reggie.compile("\\d+");
assert m1 == m2;  // Same instance returned

// Explicit cache key for user input
String userPattern = getUserInput();
ReggieMatcher matcher = Reggie.cached("user-search-pattern", userPattern);

// Check cache status
System.out.println("Cached patterns: " + Reggie.cacheSize());
System.out.println("Keys: " + Reggie.cachedPatterns());

// Clear cache (e.g., on configuration reload)
Reggie.clearCache();
```

#### Error Handling

```java
try {
    ReggieMatcher matcher = Reggie.compile("[invalid");
} catch (java.util.regex.PatternSyntaxException e) {
    System.err.println("Invalid pattern: " + e.getMessage());
}
```

#### Performance Tips

```java
// ✅ GOOD: Compile once, reuse many times
ReggieMatcher phone = Reggie.compile("\\d{3}-\\d{3}-\\d{4}");
for (String input : inputs) {
    if (phone.matches(input)) {
        // process
    }
}

// ❌ BAD: Don't compile in loops
for (String input : inputs) {
    ReggieMatcher phone = Reggie.compile("\\d{3}-\\d{3}-\\d{4}");  // Cached but wasteful
    if (phone.matches(input)) {
        // process
    }
}
```

### Compile-Time Patterns

The compile-time API generates specialized matchers during build for zero runtime overhead.

#### Step-by-Step Setup

**1. Create Pattern Provider Class**

Create an abstract class implementing `ReggiePatterns` with abstract methods annotated with `@RegexPattern`:

```java
package com.example.patterns;

import com.datadoghq.reggie.ReggiePatterns;
import com.datadoghq.reggie.annotations.RegexPattern;
import com.datadoghq.reggie.runtime.ReggieMatcher;

public abstract class ValidationPatterns implements ReggiePatterns {

    // Simple patterns
    @RegexPattern("\\d+")
    public abstract ReggieMatcher digits();

    @RegexPattern("[a-zA-Z]+")
    public abstract ReggieMatcher letters();

    // Real-world patterns
    @RegexPattern("\\d{3}-\\d{3}-\\d{4}")
    public abstract ReggieMatcher usPhone();

    @RegexPattern("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
    public abstract ReggieMatcher email();

    @RegexPattern("(?=.*[A-Z])(?=.*\\d)(?=.*[!@#$%]).{8,}")
    public abstract ReggieMatcher strongPassword();
}
```

**2. Build Your Project**

The annotation processor runs automatically during compilation:

```bash
./gradlew build
```

Generated files (in `build/generated/sources/annotationProcessor`):
- `ValidationPatterns$Impl.java` - Implementation of your pattern provider
- Individual matcher classes for each pattern

**3. Use the Patterns**

```java
import com.datadoghq.reggie.Reggie;
import com.example.patterns.ValidationPatterns;

public class Validator {
    // Singleton pattern (optional but recommended)
    private static final ValidationPatterns PATTERNS =
        Reggie.patterns(ValidationPatterns.class);

    public boolean isValidEmail(String email) {
        return PATTERNS.email().matches(email);
    }

    public boolean isStrongPassword(String password) {
        return PATTERNS.strongPassword().matches(password);
    }

    public boolean hasDigits(String text) {
        return PATTERNS.digits().find(text);
    }
}
```

#### Pattern Organization

You can organize patterns into multiple classes:

```java
// NetworkPatterns.java
public abstract class NetworkPatterns implements ReggiePatterns {
    @RegexPattern("\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b")
    public abstract ReggieMatcher ipv4();

    @RegexPattern("([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}")
    public abstract ReggieMatcher ipv6();
}

// FilePatterns.java
public abstract class FilePatterns implements ReggiePatterns {
    @RegexPattern(".*\\.java$")
    public abstract ReggieMatcher javaFile();

    @RegexPattern(".*\\.(jpg|png|gif)$")
    public abstract ReggieMatcher imageFile();
}

// Usage
NetworkPatterns net = Reggie.patterns(NetworkPatterns.class);
FilePatterns files = Reggie.patterns(FilePatterns.class);

if (net.ipv4().matches(address)) { /* ... */ }
if (files.javaFile().matches(filename)) { /* ... */ }
```

#### Compile-Time Error Detection

Invalid patterns are caught at build time:

```java
@RegexPattern("[invalid")  // Missing closing bracket
public abstract ReggieMatcher broken();

// Build output:
// error: Invalid regex pattern: Unclosed character class near index 7
//        [invalid
//                ^
```

#### IDE Integration

Modern IDEs (IntelliJ IDEA, VS Code with Java extensions) automatically run annotation processors:

1. **IntelliJ IDEA**: Enable "Annotation Processing" in Settings
2. **VS Code**: Works automatically with Java extension pack
3. **Eclipse**: Enable "Annotation Processing" in project properties

### Choosing the Right Approach

| Use Case | Recommended | Why |
|----------|-------------|-----|
| Known patterns in hot paths | **Compile-Time** | Zero overhead, compile-time validation |
| User-provided search | **Runtime** | Dynamic pattern support |
| Configuration-driven patterns | **Runtime** | Flexibility to change patterns |
| Form validation | **Compile-Time** | Patterns known at build time |
| Log parsing (fixed formats) | **Compile-Time** | Maximum performance |
| Log parsing (user filters) | **Runtime** | User can customize |
| GraalVM native-image | **Compile-Time** | No runtime bytecode generation |

**General Rule**: Use compile-time for static patterns (95% of use cases), runtime for dynamic patterns.

## API Reference

### Runtime API

#### `Reggie` Class

```java
// Compile pattern with automatic caching
public static ReggieMatcher compile(String pattern)

// Compile with explicit cache key
public static ReggieMatcher cached(String key, String pattern)

// Cache management
public static void clearCache()
public static int cacheSize()
public static Set<String> cachedPatterns()
```

#### `ReggieMatcher` Class

```java
// Test if entire string matches
public abstract boolean matches(String input)

// Find pattern anywhere in string
public abstract boolean find(String input)

// Find pattern starting at position
public abstract int findFrom(String input, int start)
// Returns: start position of match, or -1 if not found

// Return the full match or first search result with captures, or null if absent
public MatchResult match(String input)
public MatchResult findMatch(String input)

// Get the pattern string
public final String pattern()
```

### Compile-Time API

#### `@RegexPattern` Annotation

```java
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.METHOD)
public @interface RegexPattern {
    String value();  // The regex pattern
    ReggieOption[] options() default {};  // Compilation flags (e.g. ALLOW_JDK_FALLBACK)
}
```

**Requirements**:
- Applied to abstract methods
- Method must return `ReggieMatcher`
- Method must take no parameters
- Containing class must be abstract and implement `ReggiePatterns`

#### `Reggie.patterns()` Method

```java
public static <T extends ReggiePatterns> T patterns(Class<T> patternClass)
```

Returns an instance of the generated implementation class.

## Supported Features

Choose the entry point according to the syntax you need:

- **Java 21 expressions**: [**`net.mizukilab.regex.Pattern.compile`**](#java-21-pattern-and-matcher)
  compiles variable-width lookbehind (`(?<=a+)b`), nested assertions, grapheme clusters (`\X`),
  grapheme boundaries (`\b{g}`) and the previous match end (`\G`) into bytecode.
- **Reggie syntax**: `Reggie.compile()` and `@RegexPattern` choose a strategy by default.
  Use `ReggieOption.BYTECODE` to compile branches, loops and assertions directly, or
  `ReggieOption.PCRE` for the same code with PCRE numeric escapes. These options never use
  JDK fallback, even if `ALLOW_JDK_FALLBACK` is also set.

### Native regex syntax

- **Character classes**: `[abc]`, `[a-z]`, `[^abc]`, `[a-zA-Z0-9]`
- **Predefined classes**: `\d`, `\w`, `\s` (and negated: `\D`, `\W`, `\S`)
- **Quantifiers**: `*`, `+`, `?`, `{n}`, `{n,}`, `{n,m}`, including lazy (`*?`, `+?`, `??`)
  and possessive (`*+`, `++`, `?+`) forms
  - Whitespace inside quantifiers: `{ 3, 5 }`, `{ 3 }` (PCRE compatible)
- **Escape sequences**:
  - Basic: `\n`, `\t`, `\r`, `\\`, `\/`
  - Octal: `\0100` (octal 100 = '@'), `\0377`; `\1`-`\9` start a backreference, as in java.util.regex
  - Hex: `\x40` (hex 40 = '@'), `\xFF`
- **Alternation**: `|`
- **Groups**:
  - Capturing: `(...)`
  - Non-capturing: `(?:...)`
  - Named groups: `(?<name>...)`, including extraction by name
  - Atomic groups: `(?>...)`
- **Anchors**:
  - Line: `^`, `$`
  - String: `\A` (absolute start), `\Z` (end before optional newline), `\z` (absolute end)
  - Word: `\b` (word boundary), `\B` (non-word boundary)
- **Lookahead**: `(?=...)`, `(?!...)`, including checks inside repeats such as `(?:(?=\d)\d)+`
- **Lookbehind**: `(?<=...)`, `(?<!...)` with fixed width. Capture-free top-level alternatives
  may have different fixed widths, e.g. `(?<=ab|c)x`. For nested assertions or variable-width
  branches accepted by the JDK, use the Java 21 compatibility module.
- **Inline modifiers**:
  - Case-insensitive: `(?i)`
  - Dotall mode: `(?s)` - `.` matches newlines
  - Multiline: `(?m)`
  - Extended: `(?x)` - ignore whitespace and comments
  - Scoped: `(?i:...)` - modifier applies only inside the group
- **Unicode**: categories (`\p{L}`), scripts (`\p{Script=Greek}`, `\p{sc=Grek}`, `\p{IsGreek}`),
  blocks (`\p{InGreek}`, `\p{blk=Basic_Latin}`), and their `\P` negations. Use
  `\N{GREEK CAPITAL LETTER OMEGA}` for a named character. Reggie also accepts `\p{Name=...}`.
  These match UTF-16 units in the Basic Multilingual Plane, not supplementary code points.
- **Captures and backreferences**: `match` and `findMatch` return numbered and named captures,
  including variable-width groups. `(?<word>[a-z]+):\k<word>` matches `abc:abc` and captures
  `abc` as `word`. On `aaaa`, `findMatch` returns `aaaa` for `(a+)\1` and `aa` for `(a+?)\1`.
  Self-references such as `(a\1?){4}` also work.

### PCRE extensions

Use the Reggie API for PCRE-only syntax. The Java 21 API checks Java syntax first.

```java
var options = ReggieOptions.builder().enable(ReggieOption.PCRE).build();
var matcher = Reggie.compile("(abc)\\100", options);
matcher.matches("abc@"); // true
```

At build time, use `@RegexPattern(value = "(abc)\\100", options = ReggieOption.PCRE)`.
Without `PCRE`, `\100` after one capture means group 1 followed by `00`, not octal `@`.

- **Relative backreferences**: `(a)\g{-1}` matches `aa`.
- **Branch reset**: `^(?|(?<x>a)|(?<x>b))\1$` reuses group 1 and its name across alternatives.
- **Conditionals**: `(a)?(?(1)b|c)` matches `ab` or `c`. The bytecode path also handles
  repeated captures such as `^(a(?(1)\1)){4}$` on `aaaaaaaaaa`.
- **Subroutines**: `(?1)` calls group 1, `(?-2)` and `(?+1)` use relative group numbers,
  and `(?R)` calls the whole expression.
- **Backtracking control**: `(*MARK:name)`, `(*PRUNE)`, `(*THEN)`, `(*SKIP)`, `(*SKIP:name)`,
  `(*COMMIT)` and `(*FAIL)` / `(*F)`. For example, `ab(*SKIP)(*F)|b` finds only the last `b` in `abb`.

### Remaining limits

- The Java bytecode path rejects `CANON_EQ` unless `LITERAL` is set. Large generated methods
  and string constants are subject to JVM class file limits.
- `PCRE` does not implement every PCRE construct. `CorrectnessTest.testPcreBytecodeCaptures`
  checks all **364** capture cases in the included PCRE suite. All **364** pass with `PCRE`;
  the default Reggie strategy passes **345**. `testCommonPatterns` passes **123/123**.

## How It Works

### Pattern Analysis & Strategy Selection

Reggie selects a strategy based on the pattern and the captures it needs to track. Regular
patterns can use a DFA or Thompson NFA. Backreferences, lookarounds and recursive calls can
use specialized strategies or the memoized backtracker described in [Engine Comparison](#engine-comparison).
Unsupported constructs fail compilation rather than switching to a JDK matcher.

Beyond this top-level routing, some structural shapes get a dedicated fast path instead of a
general-purpose engine. For example, `BITSTATE_BYTECODE` recognizes patterns of the form
`^(?:leadingWs(kw1|kw2|...)separatorWs)?mandatoryCharSet+trailingWs*(tail)` (an optional
prefix keyword plus a mandatory scan and tail — e.g. shell-command-style patterns) and
compiles them to straight-line, non-backtracking bytecode rather than routing through the
general `BITSTATE_CAPTURE` interpreter. See
[doc/2026-07-08-bitstate-bytecode-generator-design.md](doc/2026-07-08-bitstate-bytecode-generator-design.md)
for the design rationale.

### Generated Code Examples

#### Literal Pattern (`hello`)

Generated matcher:

```java
public boolean matches(String input) {
    return input != null && input.equals("hello");
}

public boolean find(String input) {
    return input != null && input.contains("hello");
}
```

#### Phone Number (`\d{3}-\d{3}-\d{4}`)

Generated matcher (simplified):

```java
public boolean matches(String input) {
    if (input == null || input.length() != 12) return false;
    int pos = 0;

    // Check 3 digits
    for (int i = 0; i < 3; i++) {
        if (!Character.isDigit(input.charAt(pos++))) return false;
    }

    // Check dash
    if (input.charAt(pos++) != '-') return false;

    // Check 3 digits
    for (int i = 0; i < 3; i++) {
        if (!Character.isDigit(input.charAt(pos++))) return false;
    }

    // Check dash
    if (input.charAt(pos++) != '-') return false;

    // Check 4 digits
    for (int i = 0; i < 4; i++) {
        if (!Character.isDigit(input.charAt(pos++))) return false;
    }

    return pos == input.length();
}
```

#### Complex Pattern (DFA with Switch)

For patterns with multiple states, generates switch-based DFA:

```java
public boolean matches(String input) {
    if (input == null) return false;
    int state = 0;  // Initial state

    for (int i = 0; i < input.length(); i++) {
        char c = input.charAt(i);
        switch (state) {
            case 0: state = transition0(c); break;
            case 1: state = transition1(c); break;
            // ... more states
            case -1: return false;  // Error state
        }
    }

    return isAcceptState(state);
}
```

### Architecture Overview

```
┌─────────────────────────────────────────────────────┐
│                    Reggie API                        │
│  ┌──────────────┐              ┌─────────────────┐  │
│  │ Compile-Time │              │    Runtime      │  │
│  │   Patterns   │              │    Patterns     │  │
│  │ @RegexPattern│              │ Reggie.compile()│  │
│  └──────┬───────┘              └────────┬────────┘  │
└─────────┼──────────────────────────────┼───────────┘
          │                              │
          │                              │
    ┌─────▼─────────┐            ┌───────▼──────────┐
    │  Annotation   │            │     Runtime      │
    │  Processor    │            │    Compiler      │
    │ (Build Time)  │            │  (First Use)     │
    └───────┬───────┘            └────────┬─────────┘
            │                             │
            └──────────┬──────────────────┘
                       │
            ┌──────────▼──────────┐
            │   Shared Codegen    │
            │  ┌──────────────┐   │
            │  │ AST Parser   │   │
            │  │ NFA Builder  │   │
            │  │ DFA Builder  │   │
            │  │ Bytecode Gen │   │
            │  └──────────────┘   │
            └─────────────────────┘
                       │
            ┌──────────▼──────────┐
            │  Generated Matcher  │
            │    (Bytecode)       │
            └─────────────────────┘
```

## Project Structure

```
reggie/
├── reggie-annotations/     # @RegexPattern annotation definition
├── reggie-codegen/         # Shared bytecode generation (AST, NFA, DFA, codegen)
├── reggie-processor/       # Annotation processor (compile-time path)
├── reggie-runtime/         # Runtime API + interfaces
├── regine-compatible/      # Java 21 Pattern and Matcher API with generated bytecode
├── reggie-benchmark/       # Performance benchmarks and examples
├── reggie-integration-tests/ # PCRE/RE2 conformance test suites
└── doc/                    # Documentation and research notes
```

**Design Principle**: The `reggie-codegen` module contains all pattern analysis and bytecode generation logic, shared by both the annotation processor (compile-time) and runtime compiler. This eliminates code duplication and ensures consistent behavior.

## Building from Source

### Requirements

- Java 21+
- Gradle 8.11+

### Build Commands

```bash
# Clone repository
git clone https://github.com/DataDog/java-reggie.git
cd java-reggie

# Build all modules
./gradlew build

# Run tests
./gradlew test

# Run benchmarks
./gradlew :reggie-benchmark:run

# Run JMH benchmarks
./gradlew :reggie-benchmark:jmh

# Clean build
./gradlew clean build
```

### Running Examples

```bash
# Simple matcher tests with performance comparison
./gradlew :reggie-benchmark:run

# Expected output:
# Testing generated matchers...
#
# === Phone Matcher ===
# Phone Matcher: PASSED
#
# === Hello Matcher ===
# Hello Matcher: PASSED
#
# === Performance Comparison ===
# Reggie matcher: <N> ms
# JDK Pattern:    <N> ms
# Speedup:        <N>x
#
# Actual timings and speedup vary by hardware and JVM; see the Performance
# section above and run `./gradlew :reggie-benchmark:benchmarkAndReport` for
# a current, trustworthy comparison.
```

## Research & References

Reggie is based on decades of regex engine research:

- [Regular Expression Matching Can Be Simple And Fast](https://swtch.com/~rsc/regexp/regexp1.html) - Russ Cox (2007)
  - Thompson's NFA construction algorithm
  - Linear-time matching without backtracking

- [RE2: Google's linear-time regex engine](https://github.com/google/re2)
  - Production-proven DFA/NFA hybrid approach
  - Guaranteed linear-time performance

- [.NET Regex Source Generators](https://learn.microsoft.com/en-us/dotnet/standard/base-types/compilation-and-reuse-in-regular-expressions) (.NET 7+)
  - Compile-time regex generation (proves concept viability)

- [Needle: DFA-based regex with bytecode compilation](https://justinblank.com/experiments/needle.html)
  - Java bytecode generation for regex matchers

- [PCRE (Perl Compatible Regular Expressions)](https://www.pcre.org/)
  - Industry-standard regex compatibility target
  - See [PCRE extensions](#pcre-extensions) and [remaining limits](#remaining-limits).

### Novel Contributions

Based on extensive research, Reggie's hybrid compile-time/runtime approach is **novel** in the Java ecosystem:

- **No existing annotation-based compile-time regex generators for Java**
- Combines .NET's source generation concept with Java annotation processing
- Unified codegen for both compile-time and runtime paths
- Industry-proven hybrid DFA/NFA strategy

## Known Limitations

### Complexity limits

- On linear strategies, the bound holds per call. Iterating m matches over one input can cost O(n · m) on the DFA
  strategies.
- Backreferences, lookaround, atomic groups, possessive quantifiers, conditionals and recursion
  have no linear-time guarantee. On the memoized backtracker they are polynomial and capped by
  step budgets². A lookahead whose DFA has more than 64 states keeps an O(n²) find on the DFA
  strategies.

See "Performance known gaps" in
[doc/agents-fallback-and-limitations.md](doc/agents-fallback-and-limitations.md).

### Comparing matches with `java.util.regex`

This source build corrects capture offsets after overlapping greedy prefixes, checks `^` after
repeats and `$` before consuming branches, and avoids recording an extra capture for an empty
backreference in `(\1)*`. `AlgorithmicFuzzTest` compares generated cases with the JDK;
passing that sample does not imply identical behavior for every pattern.
CI allows up to 28 pre-existing divergences in this check. That limit is not a count of
current failures. See [Supported Features](#supported-features) for when to use the JDK.

## Contributing

Reggie is production-ready. Contributions are welcome!

### Areas for Contribution

- **Performance optimization**: Improve generated code quality
- **Benchmark suite**: More comprehensive performance tests
- **Documentation**: Tutorials, examples, use cases
- **Testing**: Edge cases, correctness validation

### Development Setup

1. Fork the repository
2. Create a feature branch: `git checkout -b feature/my-feature`
3. Make your changes with tests
4. Run tests: `./gradlew test`
5. Submit a pull request

See [CONTRIBUTING.md](CONTRIBUTING.md) for detailed guidelines.

## Maintainers

**kleelovelife** (@MikkoAbudo)
Email: mikkoabudo@proton.me

**Jaroslav Bachořík** (@jbachorik)
Email: jaroslav.bachorik@datadoghq.com

For security issues, please see [SECURITY.md](SECURITY.md).

## License

Apache License 2.0 - see [LICENSE](LICENSE) file for details

## Acknowledgments

- Russ Cox for [foundational regex research](https://swtch.com/~rsc/regexp/)
- Google for [RE2](https://github.com/google/re2)
- The Java community for ASM library and annotation processing
- .NET team for proving source generation viability

---

**Author**: Jaroslav Bachorik

**Questions?** Open an issue on [GitHub](https://github.com/DataDog/java-reggie)
