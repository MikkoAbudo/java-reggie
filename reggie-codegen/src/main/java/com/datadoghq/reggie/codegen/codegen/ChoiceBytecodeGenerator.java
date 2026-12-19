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
import com.datadoghq.reggie.codegen.parsing.RegexParser;
import java.util.*;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

/**
 * Emits each alternative, test, repeat and subroutine as JVM control flow. Only a backtrack or a
 * subroutine return uses the resume switch; no AST or instruction table is loaded at runtime.
 */
public final class ChoiceBytecodeGenerator {
  private static final Type BASE = Type.getObjectType("com/datadoghq/reggie/runtime/CompiledRegex");
  private final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
  private final Map<Integer, RegexNode> bodies = new HashMap<>();
  private final Map<Integer, Label> calls = new LinkedHashMap<>();
  private final List<Label> targets = new ArrayList<>();
  private final Label failed = new Label(), resume = new Label();
  private final Map<String, Integer> names;
  private final int groups;
  private final boolean javaSyntax;
  private final GeneratorAdapter code;
  private final AtomEmitter ops;
  private int slots, branches, branch;

  public ChoiceBytecodeGenerator(String name, RegexParser parser) {
    javaSyntax = parser.usesJavaSyntax();
    groups = parser.groupCount();
    names = parser.getGroupNameMap();
    slots = 3 * (groups + 1);
    writer.visit(V21, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, name, null, BASE.getInternalName(), null);
    code =
        new GeneratorAdapter(
            ACC_PROTECTED,
            new Method("execute", Type.BOOLEAN_TYPE, new Type[] {AtomEmitter.FRAME}),
            null,
            null,
            writer);
    ops = new AtomEmitter(code, failed);
  }

  public byte[] generate(RegexNode root, String pattern) {
    bodies.put(0, root);
    // Only the outermost expression has no possible next character.
    emit(root, CharSet.empty());
    ops.test("boolean accept()");
    code.push(true);
    code.returnValue();
    for (var call : calls.entrySet()) {
      code.mark(call.getValue());
      emit(bodies.get(call.getKey()));
      ops.emit("int returnToCaller()");
      code.goTo(resume);
    }
    code.mark(failed);
    if (!targets.isEmpty() || ops.hasCuts) {
      ops.emit("int retry()");
      code.mark(resume);
      Label miss = new Label();
      if (targets.isEmpty()) code.pop();
      else code.visitTableSwitchInsn(0, targets.size() - 1, miss, targets.toArray(Label[]::new));
      code.mark(miss);
    }
    code.push(false);
    code.returnValue();
    code.endMethod();
    constructor(pattern, firstCharSet(root));
    writer.visitEnd();
    return writer.toByteArray();
  }

  private void constructor(String pattern, CharSet first) {
    GeneratorAdapter init =
        new GeneratorAdapter(ACC_PUBLIC, Method.getMethod("void <init>()"), null, null, writer);
    init.loadThis();
    init.push(pattern);
    BytecodeUtil.pushInt(init, groups);
    BytecodeUtil.pushInt(init, slots);
    init.push(first == null ? null : AtomEmitter.bounds(first));
    init.invokeConstructor(BASE, Method.getMethod("void <init>(String,int,int,String)"));
    for (var entry : names.entrySet()) {
      init.loadThis();
      init.push(entry.getKey());
      BytecodeUtil.pushInt(init, entry.getValue());
      init.invokeVirtual(BASE, Method.getMethod("void named(String,int)"));
    }
    init.returnValue();
    init.endMethod();
  }

  private int address(Label label) {
    targets.add(label);
    return targets.size() - 1;
  }

  private void emit(RegexNode node) {
    emit(node, null);
  }

  private void emit(RegexNode node, CharSet continuation) {
    switch (node) {
      case EpsilonNode e -> {}
      case LiteralNode l -> ops.test("boolean point(int,int)", (int) l.ch, 0);
      case CharClassNode c ->
          ops.test("boolean ranges(String,boolean)", CodePointRanges.encode(c.chars), c.negated);
      case AnchorNode a -> ops.anchor(a);
      case CompiledAtom a -> ops.special(a, branch);
      case BackreferenceNode b -> ops.test("boolean backref(int,int)", b.groupNumber, b.flags);
      case ConcatNode c -> sequence(c.children, continuation);
      case GroupNode g -> group(g, continuation);
      case ConditionalNode c -> conditional(c);
      case AlternationNode a -> alternatives(a.alternatives);
      case BranchResetNode r -> alternatives(r.alternatives);
      case QuantifierNode q -> repeat(q, continuation);
      case AssertionNode a -> assertion(a);
      case SubroutineNode s -> call(s);
      default -> throw new UnsupportedOperationException("Cannot emit " + node);
    }
  }

  /** Keep long literal runs in the constant pool instead of emitting a call for each unit. */
  private void sequence(List<RegexNode> nodes, CharSet inherited) {
    for (int i = 0; i < nodes.size(); ) {
      RegexNode next = nodes.get(i++);
      if (next instanceof LiteralNode first
          && i < nodes.size()
          && nodes.get(i) instanceof LiteralNode) {
        var run = new StringBuilder().append(first.ch);
        while (i < nodes.size() && nodes.get(i) instanceof LiteralNode l) {
          run.append(l.ch);
          i++;
        }
        ops.test("boolean literal(String)", run.toString());
      } else emit(next, i < nodes.size() ? firstCharSet(nodes.get(i)) : inherited);
    }
  }

  private void group(GroupNode group, CharSet continuation) {
    int first = bodies.size();
    if (group.atomic) ops.emit("void enter()");
    if (group.capturing) {
      bodies.putIfAbsent(group.groupNumber, group.child);
      ops.emit("void open(int)", group.groupNumber);
    }
    emit(group.child, continuation);
    if (group.capturing) ops.emit("void close(int)", group.groupNumber);
    if (group.atomic) {
      ops.emit("void atomicEnd()");
      commitCaptures(first);
    }
  }

  // Java numbers groups in declaration order. Entry zero in bodies is the whole expression.
  private void commitCaptures(int first) {
    if (javaSyntax && bodies.size() > first)
      ops.emit("void commitCaptures(int,int)", first, bodies.size());
  }

  private void conditional(ConditionalNode c) {
    Label otherwise = new Label(), end = new Label();
    ops.emit("boolean captured(int)", c.condition);
    code.ifZCmp(GeneratorAdapter.EQ, otherwise);
    emit(c.thenBranch);
    code.goTo(end);
    code.mark(otherwise);
    if (c.elseBranch != null) emit(c.elseBranch);
    code.mark(end);
  }

  private void alternatives(List<RegexNode> nodes) {
    int parent = branch;
    branch = ++branches;
    Label end = new Label();
    for (int i = 0; i < nodes.size(); i++) {
      Label next = new Label();
      if (i + 1 < nodes.size()) ops.emit("void save(int,int)", address(next), branch);
      else ops.emit("void branch(int)", branch);
      emit(nodes.get(i));
      code.goTo(end);
      code.mark(next);
    }
    code.mark(end);
    branch = parent;
  }

  private void repeat(QuantifierNode q, CharSet continuation) {
    // Giving back a character cannot help if the required successor rejects it.
    if (q.greedy && continuation != null) {
      CharSet chars = ops.simpleSet(q.child);
      if (chars != null && chars.isDisjoint(continuation)) {
        ops.scan(chars, q.min, q.max);
        return;
      }
    }
    int slot = slots;
    slots += 2;
    Label loop = new Label(), body = new Label(), end = new Label();
    ops.emit("void initLoop(int)", slot);
    code.mark(loop);
    ops.emit(
        javaSyntax
                && q.min > 1
                && q.child instanceof GroupNode g
                && g.child instanceof AlternationNode
            ? "boolean repeatGroup(int,int,int,boolean,int)"
            : "boolean repeat(int,int,int,boolean,int)",
        slot,
        q.min,
        q.max,
        q.greedy,
        address(q.greedy ? end : body));
    code.ifZCmp(GeneratorAdapter.EQ, end);
    code.mark(body);
    repeatBody(q);
    code.goTo(loop);
    code.mark(end);
  }

  private void repeatBody(QuantifierNode q) {
    // A greedy Java group loop discards a zero-width optional iteration's own capture.
    // Still execute assertions so hitEnd, requireEnd and inner captures are observable.
    if (javaSyntax
        && q.greedy
        && !q.possessive
        && q.min == 0
        && q.max != 1
        && q.child instanceof GroupNode g
        && g.capturing
        && zeroWidthBody(g.child)) {
      bodies.putIfAbsent(g.groupNumber, g.child);
      emit(g.child);
    } else emit(q.child);
  }

  private static boolean zeroWidthBody(RegexNode node) {
    return switch (node) {
      case EpsilonNode e -> true;
      case AnchorNode a -> a.type != AnchorNode.Type.RESET_MATCH;
      case AssertionNode a -> true;
      case CompiledAtom a ->
          switch (a.kind()) {
            case BOUNDARY, PREVIOUS, WORD, NON_WORD, START, END, FINAL_END -> true;
            default -> false;
          };
      case GroupNode g -> zeroWidthBody(g.child);
      case ConcatNode seq -> seq.children.stream().allMatch(ChoiceBytecodeGenerator::zeroWidthBody);
      default -> false;
    };
  }

  /** A nullable or unknown successor must keep the normal backtracking path. */
  private CharSet firstCharSet(RegexNode node) {
    if (node instanceof GroupNode g) return firstCharSet(g.child);
    if (node instanceof QuantifierNode q && q.min > 0) return firstCharSet(q.child);
    if (node instanceof ConcatNode c && !c.children.isEmpty())
      return firstCharSet(c.children.get(0));
    return ops.simpleSet(node);
  }

  private void assertion(AssertionNode a) {
    boolean behind =
        a.type == AssertionNode.Type.POSITIVE_LOOKBEHIND
            || a.type == AssertionNode.Type.NEGATIVE_LOOKBEHIND;
    boolean negative =
        a.type == AssertionNode.Type.NEGATIVE_LOOKAHEAD
            || a.type == AssertionNode.Type.NEGATIVE_LOOKBEHIND;
    Label end = new Label();
    ops.emit("void assertion(int,boolean)", address(negative ? end : failed), negative);
    if (behind) {
      Label retry = code.mark();
      ops.emit("void behind(int)", address(retry));
    }
    int first = bodies.size();
    emit(a.subPattern);
    ops.test("boolean assertionEnd(boolean)", behind);
    // Even a negative assertion keeps captures if its body succeeded before negation.
    commitCaptures(first);
    if (negative) code.goTo(failed);
    code.mark(end);
  }

  private void call(SubroutineNode s) {
    int group = s.name == null ? Math.max(0, s.groupNumber) : names.get(s.name);
    Label after = new Label();
    ops.test("boolean call(int,int)", address(after), group);
    code.goTo(calls.computeIfAbsent(group, k -> new Label()));
    code.mark(after);
  }
}
