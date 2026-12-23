/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds which locals and methods one checked body uses, for {@link UnusedNames}.
 *
 * <p>The walk keeps its own stack, so a deeply nested body costs no call stack. It is the third walk over typed bodies
 * besides {@code de.splatgames.aether.xini.script.internal.graph.HirMentions} and
 * {@code de.splatgames.aether.xini.lsp.navigation.ScriptSites}; a new form of typed node has to be added to all of
 * them.
 *
 * <h2>Thread safety</h2>
 * An instance serves one body on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BodyUses {

    /**
     * Built-in functions and methods that always end with a value and do nothing else.
     */
    @NotNull
    private static final Set<String> HARMLESS = Set.of("contains", "ends_with", "is_empty", "is_err", "is_none",
            "is_ok", "is_some", "len", "max", "min", "starts_with", "to_string", "trim");

    /**
     * Called for every node, so the caller can observe cancellation.
     */
    @NotNull
    private final Runnable poll;

    /**
     * Expressions, statements and patterns still to visit.
     */
    @NotNull
    private final ArrayDeque<Object> open = new ArrayDeque<>();

    /**
     * Start offsets of the names that the checker resolved to a local, shared by all bodies of a file.
     */
    @NotNull
    private final Set<Integer> localNames;

    /**
     * The methods of the calls by the span of the whole call, shared by all bodies of a file; a call of anything else
     * has no method.
     */
    @NotNull
    private final Map<Span, Callee> calls;

    /**
     * The locals that the body reads.
     */
    @NotNull
    private final Set<LocalId> read = new HashSet<>();

    /**
     * The {@code let} statements that bind one name, by their start.
     */
    @NotNull
    private final Map<Integer, HirStmt.Let> lets = new HashMap<>();

    /**
     * Whether the body can do more than compute its value.
     */
    private boolean acts;

    /**
     * Whether a part of the body has an error.
     */
    private boolean hasError;

    /**
     * The closures of the body.
     */
    @NotNull
    private final List<HirExpr.Closure> closures = new ArrayList<>();

    /**
     * Creates the walk of one body.
     *
     * @param localNames receives the start offset of every name that is a local
     * @param calls receives the callee of every call
     * @param poll called for every node
     */
    private BodyUses(@NotNull final Set<Integer> localNames, @NotNull final Map<Span, Callee> calls,
                     @NotNull final Runnable poll) {
        this.localNames = localNames;
        this.calls = calls;
        this.poll = poll;
    }

    /**
     * Walks a body.
     *
     * @param body the body
     * @param localNames receives the start offset of every name that is a local
     * @param calls receives the callee of every call
     * @param poll called for every node
     * @return the locals and closures of the body
     */
    @NotNull
    static BodyUses of(@NotNull final HirExpr body, @NotNull final Set<Integer> localNames,
                       @NotNull final Map<Span, Callee> calls, @NotNull final Runnable poll) {
        final BodyUses walk = new BodyUses(localNames, calls, poll);
        walk.open.push(body);
        while (!walk.open.isEmpty()) {
            poll.run();
            switch (walk.open.pop()) {
                case final HirExpr expression -> walk.expression(expression);
                case final HirStmt statement -> walk.statement(statement);
                case final HirPattern pattern -> walk.pattern(pattern);
                default -> throw new AssertionError("no other nodes are queued");
            }
        }
        return walk;
    }

    /**
     * Reports whether the body reads a local.
     *
     * @param local the local
     * @return whether an expression of the body, closures included, reads it
     */
    boolean reads(@NotNull final LocalId local) {
        return this.read.contains(local);
    }

    /**
     * Returns the closures of the body.
     *
     * @return the closures in no particular order
     */
    @NotNull
    List<HirExpr.Closure> closures() {
        return this.closures;
    }

    /**
     * Returns the {@code let} statements that bind one name.
     *
     * @return the statements by their start
     */
    @NotNull
    Map<Integer, HirStmt.Let> lets() {
        return this.lets;
    }

    /**
     * Returns the locals that the body reads.
     *
     * @return the locals in no particular order
     */
    @NotNull
    Set<LocalId> read() {
        return this.read;
    }

    /**
     * Reports whether the body can do more than compute its value: stop the script, leave the place, change something
     * or run for long. A call counts unless it is known to be harmless.
     *
     * @return whether it can
     */
    boolean acts() {
        return this.acts;
    }

    /**
     * Reports whether a part of the body has an error.
     *
     * @return whether one has
     */
    boolean hasError() {
        return this.hasError;
    }

    /**
     * Queues nodes.
     *
     * @param nodes the nodes, {@code null} for a part that is absent
     */
    private void later(@Nullable final Object... nodes) {
        for (final Object node : nodes) {
            if (node != null) {
                this.open.push(node);
            }
        }
    }

    /**
     * Queues the nodes of a list.
     *
     * @param nodes the nodes
     */
    private void all(@NotNull final Collection<?> nodes) {
        nodes.forEach(this.open::push);
    }

    /**
     * Records a call and queues its arguments.
     *
     * @param span the span of the call
     * @param method the called method, or {@code null} for a call of anything else
     * @param arguments the arguments
     */
    private void call(@NotNull final Span span, @Nullable final MethodRef method,
                      @NotNull final Collection<?> arguments) {
        if (method != null) {
            this.calls.put(span, new Callee(method));
        } else {
            this.calls.putIfAbsent(span, new Callee(null));
        }
        this.all(arguments);
    }

    /**
     * Visits an expression.
     *
     * @param node the expression
     */
    private void expression(@NotNull final HirExpr node) {
        this.acts |= switch (node) {
            case final HirExpr.CallBuiltin call -> !HARMLESS.contains(call.function().name());
            case final HirExpr.CallMethod _, final HirExpr.Call _, final HirExpr.CallHost _,
                    final HirExpr.CallCapability _, final HirExpr.UpdateBuiltin _, final HirExpr.CallValue _,
                    final HirExpr.Return _, final HirExpr.Try _, final HirExpr.Loop _, final HirExpr.While _,
                    final HirExpr.ForEach _, final HirExpr.ForRange _, final HirExpr.Break _,
                    final HirExpr.Continue _ -> true;
            default -> false;
        };
        this.hasError |= node instanceof HirExpr.Error;
        switch (node) {
            case final HirExpr.Local local -> {
                this.read.add(local.local());
                this.localNames.add(local.span().start());
            }
            case final HirExpr.Closure closure -> {
                this.closures.add(closure);
                this.later(closure.body());
            }
            case final HirExpr.CallMethod call -> this.call(call.span(), call.method(), call.arguments());
            case final HirExpr.Call call -> this.call(call.span(), null, call.arguments());
            case final HirExpr.CallBuiltin call -> this.call(call.span(), null, call.arguments());
            case final HirExpr.CallHost call -> this.call(call.span(), null, call.arguments());
            case final HirExpr.CallCapability call -> this.call(call.span(), null, call.arguments());
            case final HirExpr.UpdateBuiltin call -> {
                this.read.add(call.target());
                this.steps(call.path());
                this.call(call.span(), null, call.arguments());
            }
            case final HirExpr.CallValue call -> {
                this.later(call.callee());
                this.call(call.span(), null, call.arguments());
            }
            case final HirExpr.Unary unary -> this.later(unary.operand());
            case final HirExpr.Binary binary -> this.later(binary.left(), binary.right());
            case final HirExpr.Block block -> {
                this.all(block.statements());
                this.later(block.tail());
            }
            case final HirExpr.If choice -> {
                choice.branches().forEach(branch -> this.later(branch.condition(), branch.block()));
                this.later(choice.otherwise());
            }
            case final HirExpr.Return jump -> this.later(jump.value());
            case final HirExpr.ListOf list -> this.all(list.elements());
            case final HirExpr.MapOf map -> map.entries().forEach(entry -> this.later(entry.key(), entry.value()));
            case final HirExpr.TupleOf tuple -> this.all(tuple.elements());
            case final HirExpr.OptionalOf optional -> this.later(optional.value());
            case final HirExpr.ResultOf result -> this.later(result.value());
            case final HirExpr.StructOf struct -> {
                struct.fields().forEach(field -> this.later(field.value()));
                this.later(struct.base());
            }
            case final HirExpr.VariantOf variant -> {
                this.calls.putIfAbsent(variant.span(), new Callee(null));
                variant.fields().forEach(field -> this.later(field.value()));
            }
            case final HirExpr.Field field -> this.later(field.receiver());
            case final HirExpr.Index index -> this.later(index.receiver(), index.index());
            case final HirExpr.Coalesce either -> this.later(either.left(), either.right());
            case final HirExpr.Interpolation text -> this.all(text.parts());
            case final HirExpr.Try attempt -> this.later(attempt.operand());
            case final HirExpr.Loop loop -> this.later(loop.body());
            case final HirExpr.While loop -> this.later(loop.condition(), loop.body());
            case final HirExpr.ForEach loop -> this.later(loop.iterable(), loop.body());
            case final HirExpr.ForRange loop -> this.later(loop.start(), loop.end(), loop.body());
            case final HirExpr.Break jump -> this.later(jump.value());
            case final HirExpr.Match match -> {
                this.later(match.scrutinee());
                match.arms().forEach(arm -> this.later(arm.pattern(), arm.guard(), arm.body()));
            }
            case final HirExpr.Matches test -> this.later(test.value(), test.pattern());
            case final HirExpr.FunctionValue _, final HirExpr.Constant _, final HirExpr.Symbol _,
                    final HirExpr.Literal _, final HirExpr.Unit _, final HirExpr.Continue _, final HirExpr.Error _,
                    final HirExpr.KeyRead _, final HirExpr.SectionRead _ -> {
                // holds neither a local nor a call
            }
        }
    }

    /**
     * Visits a statement.
     *
     * @param node the statement
     */
    private void statement(@NotNull final HirStmt node) {
        this.acts |= node instanceof HirStmt.Assign || node instanceof HirStmt.Update
                || node instanceof HirStmt.WriteKey;
        switch (node) {
            case final HirStmt.Let let -> {
                if (let.local() != null) {
                    this.lets.put(let.span().start(), let);
                }
                this.later(let.value());
            }
            case final HirStmt.Destructure let -> this.later(let.pattern(), let.value());
            case final HirStmt.Assign assignment -> this.later(assignment.value());
            case final HirStmt.Update update -> {
                this.steps(update.path());
                this.later(update.value());
            }
            case final HirStmt.Expr expression -> this.later(expression.expression());
            case final HirStmt.WriteKey write -> this.later(write.value());
        }
    }

    /**
     * Queues the index expressions of an assigned place.
     *
     * @param steps the place
     */
    private void steps(@NotNull final List<HirStmt.Update.Step> steps) {
        for (final HirStmt.Update.Step step : steps) {
            if (step instanceof final HirStmt.Update.Step.Index index) {
                this.later(index.index());
            }
        }
    }

    /**
     * Visits a pattern.
     *
     * @param node the pattern
     */
    private void pattern(@NotNull final HirPattern node) {
        switch (node) {
            case final HirPattern.Binding binding -> {
                this.localNames.add(binding.span().start());
                this.later(binding.pattern());
            }
            case final HirPattern.Constant constant -> this.later(constant.value());
            case final HirPattern.Range range -> this.later(range.start(), range.end());
            case final HirPattern.Tuple tuple -> this.all(tuple.elements());
            case final HirPattern.OptionalOf optional -> this.later(optional.value());
            case final HirPattern.ResultOf result -> this.later(result.value());
            case final HirPattern.Struct struct -> struct.fields().forEach(field -> this.later(field.pattern()));
            case final HirPattern.Variant variant -> variant.fields().forEach(field -> this.later(field.pattern()));
            case final HirPattern.DynamicValue dynamic -> this.later(dynamic.value());
            case final HirPattern.Or either -> this.all(either.alternatives());
            case final HirPattern.Wildcard _, final HirPattern.Literal _, final HirPattern.Never _,
                    final HirPattern.Error _ -> {
                // holds neither a local nor a call
            }
        }
    }

    /**
     * What a call calls.
     *
     * @param method the method of a struct or enum, or {@code null} for anything else
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Callee(@Nullable MethodRef method) {
    }
}
