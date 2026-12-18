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

package de.splatgames.aether.xini.script.internal.graph;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Lists the functions, methods and constants that a checked body names, and the effects that it has itself.
 *
 * <p>A function that is passed on as a value counts like one that is called. The walk keeps its own stack. Besides
 * the names it finds the writes to keys, the calls of host functions and capabilities, the lookups of keys by name at
 * run time and the names of the preprocessor symbols that the body reads.
 *
 * <p>The language server walks typed bodies once more, in
 * {@code de.splatgames.aether.xini.lsp.navigation.ScriptSites}, to find the places that name items; a new form of
 * typed node has to be added to both walks.
 *
 * <h2>Thread safety</h2>
 * An instance serves one body on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HirMentions {

    /**
     * How deep a type is searched for quantity types; deeper arguments cannot be written in a script.
     */
    private static final int MAX_TYPE_DEPTH = 16;

    /**
     * Budget stepped for every node.
     */
    @NotNull private final Budget budget;
    /**
     * Expressions, statements and patterns still to visit.
     */
    @NotNull private final ArrayDeque<Object> open = new ArrayDeque<>();
    /**
     * What was found.
     */
    @NotNull private final List<Mention> found = new ArrayList<>();
    /**
     * Writes to keys.
     */
    @NotNull private final List<HirStmt.WriteKey> writes = new ArrayList<>();
    /**
     * Calls of host functions.
     */
    @NotNull private final List<HirExpr.CallHost> hosts = new ArrayList<>();
    /**
     * Calls of capability functions.
     */
    @NotNull private final List<HirExpr.CallCapability> capabilities = new ArrayList<>();
    /**
     * Lookups of keys by name at run time.
     */
    @NotNull private final List<Span> lookups = new ArrayList<>();
    /**
     * Names of the preprocessor symbols that the body reads, once per read.
     */
    @NotNull private final List<String> symbols = new ArrayList<>();
    /**
     * The structure and enumeration declarations that the body constructs or matches.
     */
    @NotNull private final List<Mention> types = new ArrayList<>();

    /**
     * The quantity types that the types of the expressions contain, once per expression and type.
     */
    @NotNull private final List<QuantityUse> quantities = new ArrayList<>();

    /**
     * Stores the budget.
     *
     * @param budget budget stepped for every node
     */
    private HirMentions(@NotNull final Budget budget) {
        this.budget = budget;
    }

    /**
     * Walks a body.
     *
     * @param body the body
     * @param budget budget stepped for every node
     * @return the names in no particular order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Mention> of(@NotNull final HirExpr body, @NotNull final Budget budget) {
        return walk(body, budget).mentions();
    }

    /**
     * Walks a body and keeps everything that it finds.
     *
     * @param body the body
     * @param budget budget stepped for every node
     * @return the names and the effects, each list in no particular order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Walk walk(@NotNull final HirExpr body, @NotNull final Budget budget) {
        final HirMentions walk = new HirMentions(budget);
        walk.open.push(body);
        while (!walk.open.isEmpty()) {
            walk.budget.step();
            switch (walk.open.pop()) {
                case final HirExpr expression -> walk.expression(expression);
                case final HirStmt statement -> walk.statement(statement);
                case final HirPattern pattern -> walk.pattern(pattern);
                default -> throw new AssertionError("no other nodes are queued");
            }
        }
        return new Walk(walk.found, walk.writes, walk.hosts, walk.capabilities, walk.lookups,
                walk.symbols, walk.types, walk.quantities);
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
     * Records the quantity types inside a type.
     *
     * @param type the type of an expression
     * @param span the span of the expression
     * @param depth how deep the type is nested
     */
    private void quantitiesOf(@NotNull final CheckType type, @NotNull final Span span, final int depth) {
        final XiniType atom = type.form() == CheckType.Form.ATOM ? type.atom() : null;
        if (atom != null && atom.kind() == XiniValueKind.QUANTITY) {
            this.quantities.add(new QuantityUse(atom, span));
        }
        if (depth < MAX_TYPE_DEPTH) {
            for (final CheckType argument : type.arguments()) {
                this.quantitiesOf(argument, span, depth + 1);
            }
        }
    }

    /**
     * Visits an expression.
     *
     * @param node the expression
     */
    private void expression(@NotNull final HirExpr node) {
        this.quantitiesOf(node.type(), node.span(), 0);
        switch (node) {
            case final HirExpr.Call call -> {
                this.found.add(new Mention(call.function(), null, call.span()));
                this.all(call.arguments());
            }
            case final HirExpr.FunctionValue value ->
                    this.found.add(new Mention(value.function(), null, value.span()));
            case final HirExpr.Constant constant ->
                    this.found.add(new Mention(constant.item(), null, constant.span()));
            case final HirExpr.CallMethod call -> {
                final MethodRef method = call.method();
                this.found.add(new Mention(method.owner(), method.name(), call.span()));
                this.all(call.arguments());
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
                this.types.add(new Mention(struct.declaration(), null, struct.span()));
                struct.fields().forEach(field -> this.later(field.value()));
                this.later(struct.base());
            }
            case final HirExpr.VariantOf variant -> {
                this.types.add(new Mention(variant.declaration(), null, variant.span()));
                variant.fields().forEach(field -> this.later(field.value()));
            }
            case final HirExpr.Field field -> this.later(field.receiver());
            case final HirExpr.Index index -> this.later(index.receiver(), index.index());
            case final HirExpr.Coalesce either -> this.later(either.left(), either.right());
            case final HirExpr.Interpolation text -> this.all(text.parts());
            case final HirExpr.CallBuiltin call -> {
                if (call.function().receiver() == BuiltinSignature.Receiver.SECTION
                        && "get".equals(call.function().name())) {
                    this.lookups.add(call.span());
                }
                this.all(call.arguments());
            }
            case final HirExpr.CallHost call -> {
                this.hosts.add(call);
                this.all(call.arguments());
            }
            case final HirExpr.CallCapability call -> {
                this.capabilities.add(call);
                this.all(call.arguments());
            }
            case final HirExpr.UpdateBuiltin call -> {
                this.steps(call.path());
                this.all(call.arguments());
            }
            case final HirExpr.CallValue call -> {
                this.later(call.callee());
                this.all(call.arguments());
            }
            case final HirExpr.Closure closure -> this.later(closure.body());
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
            case final HirExpr.Symbol symbol -> this.symbols.add(symbol.symbol().name().text());
            case final HirExpr.Literal _, final HirExpr.Unit _, final HirExpr.Local _, final HirExpr.Continue _,
                    final HirExpr.Error _, final HirExpr.KeyRead _, final HirExpr.SectionRead _ -> {
                // names no item
            }
        }
    }

    /**
     * Visits a statement.
     *
     * @param node the statement
     */
    private void statement(@NotNull final HirStmt node) {
        switch (node) {
            case final HirStmt.Let let -> this.later(let.value());
            case final HirStmt.Destructure let -> this.later(let.pattern(), let.value());
            case final HirStmt.Assign assignment -> this.later(assignment.value());
            case final HirStmt.Update update -> {
                this.steps(update.path());
                this.later(update.value());
            }
            case final HirStmt.Expr expression -> this.later(expression.expression());
            case final HirStmt.WriteKey write -> {
                this.writes.add(write);
                this.later(write.value());
            }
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
            case final HirPattern.Binding binding -> this.later(binding.pattern());
            case final HirPattern.Constant constant -> this.later(constant.value());
            case final HirPattern.Range range -> this.later(range.start(), range.end());
            case final HirPattern.Tuple tuple -> this.all(tuple.elements());
            case final HirPattern.OptionalOf optional -> this.later(optional.value());
            case final HirPattern.ResultOf result -> this.later(result.value());
            case final HirPattern.Struct struct -> {
                this.types.add(new Mention(struct.declaration(), null, struct.span()));
                struct.fields().forEach(field -> this.later(field.pattern()));
            }
            case final HirPattern.Variant variant -> {
                this.types.add(new Mention(variant.declaration(), null, variant.span()));
                variant.fields().forEach(field -> this.later(field.pattern()));
            }
            case final HirPattern.DynamicValue dynamic -> this.later(dynamic.value());
            case final HirPattern.Or either -> this.all(either.alternatives());
            case final HirPattern.Wildcard _, final HirPattern.Literal _, final HirPattern.Never _,
                    final HirPattern.Error _ -> {
                // names no item
            }
        }
    }

    /**
     * Describes one name in a body.
     *
     * @param item the function or constant, or the type that a method belongs to
     * @param method name of the method, or {@code null}
     * @param span where the body names it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Mention(@NotNull XiniSymbol.Item item, @Nullable String method, @NotNull Span span) {
    }

    /**
     * A quantity type that the type of an expression contains.
     *
     * @param type the quantity type
     * @param span where the expression stands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record QuantityUse(@NotNull XiniType type, @NotNull Span span) {
    }

    /**
     * What a walk found.
     *
     * @param mentions the names of items
     * @param writes the writes to keys
     * @param hosts the calls of host functions
     * @param capabilities the calls of capability functions
     * @param lookups where a key is looked up by name at run time
     * @param symbols the names of the preprocessor symbols that the body reads
     * @param types the structure and enumeration declarations that the body builds or matches
     * @param quantities the quantity types that the types of the expressions contain
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Walk(@NotNull List<Mention> mentions, @NotNull List<HirStmt.WriteKey> writes,
                @NotNull List<HirExpr.CallHost> hosts, @NotNull List<HirExpr.CallCapability> capabilities,
                @NotNull List<Span> lookups, @NotNull List<String> symbols,
                @NotNull List<Mention> types, @NotNull List<QuantityUse> quantities) {
    }
}
