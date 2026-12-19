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

final class JdkMatcher extends Matcher {
  private final java.util.regex.Matcher matcher;

  JdkMatcher(Pattern pattern, CharSequence input) {
    super(pattern);
    matcher = pattern.jdk.matcher(input);
  }

  @Override
  java.util.regex.Matcher jdk() {
    return matcher;
  }

  @Override
  public boolean matches() {
    return matcher.matches();
  }

  @Override
  public boolean find() {
    return matcher.find();
  }

  @Override
  public boolean find(int start) {
    return matcher.find(start);
  }
}
