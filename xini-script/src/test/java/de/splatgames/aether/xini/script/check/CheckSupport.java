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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.internal.item.CheckEnvironments;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads a script text, checks one of its functions and reports the result in a form tests can compare.
 *
 * <p>The helpers wrap a function body in a file with an {@code allow} header, so a test writes only the body, the
 * parameter list and the result type. A diagnostic is reduced to its code, severity, line and column in the one file
 * and its plain message; lines and columns count from one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckSupport {

    /**
     * Name of the function that the wrapper declares.
     */
    static final String NAME = "t";

    /**
     * Prevents construction of the static helper.
     */
    private CheckSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * One reported diagnostic.
     *
     * @param code the code identifier
     * @param severity the severity name
     * @param line the one-based line
     * @param column the one-based column
     * @param message the plain message
     * @param helps the plain texts of the help notes
     * @param suggestions the offered changes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Reported(@NotNull String code, @NotNull String severity, int line, int column, @NotNull String message,
                    @NotNull List<String> helps, @NotNull List<Suggestion> suggestions) {
    }

    /**
     * Everything one check produced.
     *
     * @param function the checked function
     * @param diagnostics the diagnostics in report order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull HirFunction function, @NotNull List<Reported> diagnostics) {

        /**
         * Lists the codes in report order.
         *
         * @return the code identifiers
         */
        @NotNull
        List<String> codes() {
            return this.diagnostics.stream().map(Reported::code).toList();
        }

        /**
         * Lists the codes that are errors or bugs, in report order.
         *
         * @return the code identifiers of errors
         */
        @NotNull
        List<String> errors() {
            return this.diagnostics.stream().filter(item -> !item.severity().equals("WARNING"))
                    .map(Reported::code).toList();
        }

        /**
         * Finds the first diagnostic of a code.
         *
         * @param code the code identifier
         * @return the diagnostic
         */
        @NotNull
        Reported first(@NotNull final String code) {
            return this.diagnostics.stream().filter(item -> item.code().equals(code)).findFirst()
                    .orElseThrow(() -> new AssertionError("no " + code + " in " + this.codes()));
        }
    }

    /**
     * A loaded text with everything needed to create checkers for one function.
     *
     * @param source the source text
     * @param item the function's symbol
     * @param declaration the function's syntax
     * @param diagnostics the sink of the environment
     * @param environment the environment
     * @param syntaxErrors the codes of the errors that the parser reported for the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Prepared(@NotNull String source, @NotNull XiniSymbol.Item item, @NotNull FnDeclView declaration,
                    @NotNull Diagnostics diagnostics, @NotNull CheckEnvironment environment,
                    @NotNull List<String> syntaxErrors) {

        /**
         * Lists the diagnostics reported so far.
         *
         * @return the reduced diagnostics
         */
        @NotNull
        List<Reported> reported() {
            return reduce(this.source, this.diagnostics.snapshot().all());
        }
    }

    /**
     * Lists every expression of a tree, statements and branches included, without recursion.
     *
     * @param root the root expression
     * @return the expressions in pre-order
     */
    @NotNull
    static List<HirExpr> nodes(@NotNull final HirExpr root) {
        final List<HirExpr> result = new ArrayList<>();
        final ArrayDeque<HirExpr> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final HirExpr current = pending.pop();
            result.add(current);
            children(current).reversed().forEach(pending::push);
        }
        return result;
    }

    /**
     * Counts the levels of a tree: the number of expressions on the longest path from the root.
     *
     * @param root the root expression
     * @return the depth, counting the root as one
     */
    static int depth(@NotNull final HirExpr root) {
        int best = 0;
        final ArrayDeque<HirExpr> nodes = new ArrayDeque<>();
        final ArrayDeque<Integer> levels = new ArrayDeque<>();
        nodes.push(root);
        levels.push(1);
        while (!nodes.isEmpty()) {
            final HirExpr current = nodes.pop();
            final int level = levels.pop();
            best = Math.max(best, level);
            for (final HirExpr child : children(current)) {
                nodes.push(child);
                levels.push(level + 1);
            }
        }
        return best;
    }

    /**
     * Lists the nodes that stand for a mistake, in expressions, statements and patterns.
     *
     * @param root the root expression
     * @return the error nodes
     */
    @NotNull
    static List<Object> errorNodes(@NotNull final HirExpr root) {
        final List<Object> result = new ArrayList<>();
        final ArrayDeque<Object> nodes = new ArrayDeque<>();
        nodes.push(root);
        while (!nodes.isEmpty()) {
            final Object current = nodes.pop();
            if (current instanceof HirExpr.Error || current instanceof HirPattern.Error) {
                result.add(current);
            }
            parts(current).forEach(nodes::push);
        }
        return result;
    }

    /**
     * Lists what is directly inside a node of any kind.
     *
     * @param current an expression, a statement, a pattern or one of their parts
     * @return the inner nodes
     */
    @NotNull
    private static List<Object> parts(@NotNull final Object current) {
        final List<Object> kids = new ArrayList<>();
        switch (current) {
            case final HirExpr.Block block -> {
                kids.addAll(block.statements());
                if (block.tail() != null) {
                    kids.add(block.tail());
                }
            }
            case final HirStmt.Let let -> kids.add(let.value());
            case final HirStmt.Assign assign -> kids.add(assign.value());
            case final HirStmt.Destructure parts -> {
                kids.add(parts.pattern());
                kids.add(parts.value());
            }
            case final HirExpr.Match match -> {
                kids.add(match.scrutinee());
                kids.addAll(match.arms());
            }
            case final HirExpr.Match.Arm arm -> {
                kids.add(arm.pattern());
                if (arm.guard() != null) {
                    kids.add(arm.guard());
                }
                kids.add(arm.body());
            }
            case final HirExpr.Matches condition -> {
                kids.add(condition.value());
                kids.add(condition.pattern());
            }
            case final HirPattern.FieldPattern field -> kids.add(field.pattern());
            case final HirPattern pattern -> kids.addAll(patternParts(pattern));
            case final HirStmt.Expr expression -> kids.add(expression.expression());
            case final HirStmt.WriteKey write -> kids.add(write.value());
            case final HirStmt.Update update -> {
                kids.addAll(update.path());
                kids.add(update.value());
            }
            case final HirStmt.Update.Step.Index index -> kids.add(index.index());
            case final HirExpr.UpdateBuiltin call -> {
                kids.addAll(call.path());
                kids.addAll(call.arguments());
            }
            case final HirExpr.If conditional -> {
                kids.addAll(conditional.branches());
                if (conditional.otherwise() != null) {
                    kids.add(conditional.otherwise());
                }
            }
            case final HirExpr.If.Branch branch -> {
                kids.add(branch.condition());
                kids.add(branch.block());
            }
            case final HirExpr.MapOf map -> kids.addAll(map.entries());
            case final HirExpr.MapOf.Entry entry -> {
                kids.add(entry.key());
                kids.add(entry.value());
            }
            case final HirExpr.StructOf struct -> {
                kids.addAll(struct.fields());
                if (struct.base() != null) {
                    kids.add(struct.base());
                }
            }
            case final HirExpr.VariantOf variant -> kids.addAll(variant.fields());
            case final HirExpr.FieldValue value -> kids.add(value.value());
            case final HirExpr expression -> kids.addAll(children(expression));
            default -> {
            }
        }
        return kids;
    }

    /**
     * Counts the levels of a tree the way the stored invariant does: statements and conditional branches count as
     * levels as well, and a chain of binary operations counts as one.
     *
     * @param root the root expression
     * @return the number of nodes on the longest path, counting the root as one
     */
    static int fullDepth(@NotNull final HirExpr root) {
        int best = 0;
        final ArrayDeque<Object> nodes = new ArrayDeque<>();
        final ArrayDeque<Integer> levels = new ArrayDeque<>();
        nodes.push(root);
        levels.push(1);
        while (!nodes.isEmpty()) {
            final Object current = nodes.pop();
            final int level = levels.pop();
            best = Math.max(best, level);
            for (final Object child : parts(current)) {
                // a chain of operations along the left side is one level, as the checker counts it
                final boolean link = current instanceof final HirExpr.Binary binary && child == binary.left()
                        && child instanceof HirExpr.Binary;
                nodes.push(child);
                levels.push(link ? level : level + 1);
            }
        }
        return best;
    }

    /**
     * Lists the records directly below a pattern.
     *
     * @param pattern the pattern
     * @return the nested patterns, field records and constant expressions in source order
     */
    @NotNull
    private static List<Object> patternParts(@NotNull final HirPattern pattern) {
        return switch (pattern) {
            case final HirPattern.Wildcard _, final HirPattern.Literal _, final HirPattern.Never _,
                    final HirPattern.Error _ -> List.of();
            case final HirPattern.Binding binding -> binding.pattern() == null ? List.of()
                    : List.of(binding.pattern());
            case final HirPattern.Constant constant -> List.of(constant.value());
            case final HirPattern.Range range -> List.of(range.start(), range.end());
            case final HirPattern.Tuple tuple -> List.copyOf(tuple.elements());
            case final HirPattern.OptionalOf optional -> optional.value() == null ? List.of()
                    : List.of(optional.value());
            case final HirPattern.ResultOf result -> List.of(result.value());
            case final HirPattern.DynamicValue dynamic -> List.of(dynamic.value());
            case final HirPattern.Struct struct -> List.copyOf(struct.fields());
            case final HirPattern.Variant variant -> List.copyOf(variant.fields());
            case final HirPattern.Or either -> List.copyOf(either.alternatives());
        };
    }

    /**
     * Lists the direct sub-expressions of a node.
     *
     * @param node the node
     * @return the children in source order
     */
    @NotNull
    private static List<HirExpr> children(@NotNull final HirExpr node) {
        final List<HirExpr> result = new ArrayList<>();
        switch (node) {
            case final HirExpr.Unary unary -> result.add(unary.operand());
            case final HirExpr.Binary binary -> {
                result.add(binary.left());
                result.add(binary.right());
            }
            case final HirExpr.Call call -> result.addAll(call.arguments());
            case final HirExpr.Return returned -> {
                if (returned.value() != null) {
                    result.add(returned.value());
                }
            }
            case final HirExpr.Block block -> {
                for (final HirStmt statement : block.statements()) {
                    switch (statement) {
                        case final HirStmt.Let let -> result.add(let.value());
                        case final HirStmt.Assign assign -> result.add(assign.value());
                        case final HirStmt.Destructure parts -> result.add(parts.value());
                        case final HirStmt.Expr expression -> result.add(expression.expression());
                        case final HirStmt.WriteKey write -> result.add(write.value());
                        case final HirStmt.Update update -> {
                            for (final HirStmt.Update.Step step : update.path()) {
                                if (step instanceof final HirStmt.Update.Step.Index index) {
                                    result.add(index.index());
                                }
                            }
                            result.add(update.value());
                        }
                    }
                }
                if (block.tail() != null) {
                    result.add(block.tail());
                }
            }
            case final HirExpr.If conditional -> {
                for (final HirExpr.If.Branch branch : conditional.branches()) {
                    result.add(branch.condition());
                    result.add(branch.block());
                }
                if (conditional.otherwise() != null) {
                    result.add(conditional.otherwise());
                }
            }
            case final HirExpr.ListOf list -> result.addAll(list.elements());
            case final HirExpr.MapOf map -> map.entries().forEach(entry -> {
                result.add(entry.key());
                result.add(entry.value());
            });
            case final HirExpr.TupleOf tuple -> result.addAll(tuple.elements());
            case final HirExpr.OptionalOf optional -> {
                if (optional.value() != null) {
                    result.add(optional.value());
                }
            }
            case final HirExpr.ResultOf value -> result.add(value.value());
            case final HirExpr.StructOf struct -> {
                struct.fields().forEach(field -> result.add(field.value()));
                if (struct.base() != null) {
                    result.add(struct.base());
                }
            }
            case final HirExpr.VariantOf variant -> variant.fields().forEach(field -> result.add(field.value()));
            case final HirExpr.Field field -> result.add(field.receiver());
            case final HirExpr.Index index -> {
                result.add(index.receiver());
                result.add(index.index());
            }
            case final HirExpr.Coalesce coalesce -> {
                result.add(coalesce.left());
                result.add(coalesce.right());
            }
            case final HirExpr.Interpolation template -> result.addAll(template.parts());
            case final HirExpr.CallMethod call -> result.addAll(call.arguments());
            case final HirExpr.CallBuiltin call -> result.addAll(call.arguments());
            case final HirExpr.CallHost call -> result.addAll(call.arguments());
            case final HirExpr.CallCapability call -> result.addAll(call.arguments());
            case final HirExpr.UpdateBuiltin call -> {
                for (final HirStmt.Update.Step step : call.path()) {
                    if (step instanceof final HirStmt.Update.Step.Index index) {
                        result.add(index.index());
                    }
                }
                result.addAll(call.arguments());
            }
            case final HirExpr.CallValue call -> {
                result.add(call.callee());
                result.addAll(call.arguments());
            }
            case final HirExpr.Closure closure -> result.add(closure.body());
            case final HirExpr.Try attempt -> result.add(attempt.operand());
            case final HirExpr.Loop loop -> result.add(loop.body());
            case final HirExpr.While loop -> {
                result.add(loop.condition());
                result.add(loop.body());
            }
            case final HirExpr.ForEach loop -> {
                result.add(loop.iterable());
                result.add(loop.body());
            }
            case final HirExpr.ForRange loop -> {
                result.add(loop.start());
                result.add(loop.end());
                result.add(loop.body());
            }
            case final HirExpr.Break jump -> {
                if (jump.value() != null) {
                    result.add(jump.value());
                }
            }
            case final HirExpr.Match match -> {
                result.add(match.scrutinee());
                for (final HirExpr.Match.Arm arm : match.arms()) {
                    if (arm.guard() != null) {
                        result.add(arm.guard());
                    }
                    result.add(arm.body());
                }
            }
            case final HirExpr.Matches condition -> result.add(condition.value());
            case final HirExpr.Literal _, final HirExpr.Unit _, final HirExpr.Local _, final HirExpr.Constant _,
                    final HirExpr.Symbol _, final HirExpr.Error _, final HirExpr.FunctionValue _,
                    final HirExpr.Continue _, final HirExpr.KeyRead _, final HirExpr.SectionRead _ -> {
            }
        }
        return result;
    }

    /**
     * Wraps a function body in a file with extra header lines.
     *
     * @param header header lines placed after {@code #scripts allow}, each ending in a line feed
     * @param parameters the parameter list without parentheses
     * @param result the result type
     * @param body the statements and tail of the body
     * @return the complete source text
     */
    @NotNull
    static String wrapWithHeader(@NotNull final String header, @NotNull final String parameters,
                                 @NotNull final String result, @NotNull final String body) {
        return "#xini 1\n#scripts allow\n" + header + "\nscript {\n fn " + NAME + "(" + parameters + ") -> "
                + result + " {\n " + body + "\n }\n}\n";
    }

    /**
     * Returns the block of a checked function.
     *
     * @param outcome the outcome
     * @return the body block
     */
    @NotNull
    static HirExpr.Block block(@NotNull final Outcome outcome) {
        return (HirExpr.Block) outcome.function().body();
    }

    /**
     * Returns the value of the n-th statement, which must be a {@code let}.
     *
     * @param outcome the outcome
     * @param index the statement index
     * @return the initialiser
     */
    @NotNull
    static HirExpr letValue(@NotNull final Outcome outcome, final int index) {
        return ((HirStmt.Let) block(outcome).statements().get(index)).value();
    }

    /**
     * Returns the tail of the body block.
     *
     * @param outcome the outcome
     * @return the tail expression
     */
    @NotNull
    static HirExpr tail(@NotNull final Outcome outcome) {
        return Objects.requireNonNull(block(outcome).tail(), "tail");
    }

    /**
     * Describes a literal or symbol node as {@code type:value}, and any other node by its simple class name.
     *
     * @param expression the node
     * @return the description
     */
    @NotNull
    static String show(@NotNull final HirExpr expression) {
        if (expression instanceof final HirExpr.Literal literal) {
            return literal.type().name() + ":" + literal.value().toJava();
        }
        if (expression instanceof final HirExpr.Symbol symbol) {
            return "symbol " + symbol.type().name() + ":" + symbol.value().toJava();
        }
        return expression.getClass().getSimpleName();
    }

    /**
     * Describes an expression tree of data nodes in a short notation, literals with their types.
     *
     * @param root the expression
     * @return the description
     */
    @NotNull
    static String data(@NotNull final HirExpr root) {
        return switch (root) {
            case final HirExpr.ListOf list -> "[" + joined(list.elements()) + "]";
            case final HirExpr.MapOf map -> "{" + String.join(", ", map.entries().stream()
                    .map(entry -> data(entry.key()) + " = " + data(entry.value())).toList()) + "}";
            case final HirExpr.TupleOf tuple -> "(" + joined(tuple.elements()) + ")";
            case final HirExpr.OptionalOf value -> value.value() == null ? "None" : "Some(" + data(value.value())
                    + ")";
            case final HirExpr.ResultOf value -> (value.ok() ? "Ok(" : "Err(") + data(value.value()) + ")";
            case final HirExpr.StructOf struct -> struct.declaration().name().text() + values(struct.fields())
                    + (struct.base() == null ? "" : " .. " + data(struct.base()));
            case final HirExpr.VariantOf variant -> variant.declaration().name().text() + "#" + variant.variant()
                    + values(variant.fields());
            case final HirExpr.Field field -> data(field.receiver()) + "." + field.index();
            case final HirExpr.Index index -> data(index.receiver()) + "[" + data(index.index()) + "]";
            case final HirExpr.Coalesce value -> "(" + data(value.left()) + " ?? " + data(value.right()) + ")";
            case final HirExpr.Interpolation template -> "`" + joined(template.parts()) + "`";
            case final HirExpr.Local local -> local.local().name();
            case final HirExpr.CallMethod call -> call.method().owner().name().text() + "::" + call.method().name()
                    + "(" + joined(call.arguments()) + ")";
            case final HirExpr.CallBuiltin call -> call.function().name()
                    + (call.typeArgument() == null ? "" : "<" + call.typeArgument().name() + ">")
                    + "(" + joined(call.arguments()) + ")";
            case final HirExpr.CallHost call -> (call.isVolatile() ? "volatile " : "") + "host::"
                    + call.function().name().text() + "(" + joined(call.arguments()) + ")";
            case final HirExpr.CallCapability call -> call.function().module() + "::"
                    + call.function().functionName() + "(" + joined(call.arguments()) + ")";
            case final HirExpr.UpdateBuiltin call -> call.target().name() + String.join("", call.path().stream()
                    .map(step -> switch (step) {
                        case final HirStmt.Update.Step.Field field -> "." + field.index();
                        case final HirStmt.Update.Step.Index index -> "[" + data(index.index()) + "]";
                    }).toList()) + "." + call.function().name() + "(" + joined(call.arguments()) + ")";
            case final HirExpr.CallValue call -> data(call.callee()) + "(" + joined(call.arguments()) + ")";
            case final HirExpr.FunctionValue function -> "fn " + function.function().name().text();
            case final HirExpr.Closure closure -> "|" + String.join(", ", closure.parameters().stream()
                    .map(LocalId::name).toList()) + "| " + data(closure.body());
            case final HirExpr.Try attempt -> data(attempt.operand()) + "?" + attempt.mode();
            default -> show(root);
        };
    }

    /**
     * Describes expressions in order.
     *
     * @param nodes the expressions
     * @return the descriptions separated by commas
     */
    @NotNull
    private static String joined(@NotNull final List<HirExpr> nodes) {
        return String.join(", ", nodes.stream().map(CheckSupport::data).toList());
    }

    /**
     * Describes field values with their positions.
     *
     * @param fields the values
     * @return the description in braces
     */
    @NotNull
    private static String values(@NotNull final List<HirExpr.FieldValue> fields) {
        return "{" + String.join(", ", fields.stream().map(field -> field.index() + ": " + data(field.value()))
                .toList()) + "}";
    }

    /**
     * Wraps a function body in a file.
     *
     * @param declarations item declarations placed before the function
     * @param parameters the parameter list without parentheses
     * @param result the result type
     * @param body the statements and tail of the body
     * @return the complete source text
     */
    @NotNull
    static String wrap(@NotNull final String declarations, @NotNull final String parameters,
                       @NotNull final String result, @NotNull final String body) {
        return "#xini 1\n#scripts allow\n\nscript {\n" + declarations + "\n fn " + NAME + "(" + parameters
                + ") -> " + result + " {\n " + body + "\n }\n}\n";
    }

    /**
     * Loads a text and prepares the checker environment of one function.
     *
     * @param source the complete source text
     * @param function the function name
     * @param budget the budget of the environment
     * @return the prepared function
     */
    @NotNull
    static Prepared prepare(@NotNull final String source, @NotNull final String function,
                            @NotNull final Budget budget) {
        return prepare(Map.of("t.xini", source), "t.xini", function, budget);
    }

    /**
     * Loads several files and prepares the checker environment of one function of the root file.
     *
     * @param files file names and texts
     * @param root name of the root file, which holds the function
     * @param function the function name
     * @param budget the budget of the environment
     * @return the prepared function
     */
    @NotNull
    static Prepared prepare(@NotNull final Map<String, String> files, @NotNull final String root,
                            @NotNull final String function, @NotNull final Budget budget) {
        final String source = files.get(root);
        final ScriptLoads.Load load = ScriptLoads.files(files, root);
        final FileKey fileKey = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, fileKey);
        final ScriptItems.Declaration declaration = Objects.requireNonNull(
                items.find(function, XiniNamespace.VALUE), "function " + function);
        final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, fileKey);
        final SyntaxNode node = Objects.requireNonNull(syntax.tree(), "tree").root()
                .coveringNode(declaration.span().range());
        final FnDeclView view = (FnDeclView) Objects.requireNonNull(ScriptItemView.TYPE.cast(node), "fn view");
        final ResourceId file = load.key().root();
        final XiniSymbols symbols = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, fileKey).symbols();
        final Diagnostics diagnostics = Diagnostics.create();
        final CheckEnvironment environment = CheckEnvironments.of(file,
                load.evaluator().get(XiniScriptQueries.SCOPES, load.key()),
                load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key()), symbols,
                load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, fileKey), diagnostics, budget,
                () -> load.evaluator().get(XiniScriptQueries.USE_SITE, fileKey))
                .withExterns(load.evaluator().get(XiniScriptQueries.EXTERN_DECLARATIONS, fileKey))
                .withMinor(load.evaluator().get(XiniModelQueries.HEADER, fileKey).versionMinor())
                .withAllowances(items::isAllowed);
        return new Prepared(source, declaration.symbol(), view, diagnostics, environment,
                load.evaluator().accumulated(XiniScriptQueries.SCRIPT_SYNTAX, fileKey, Accumulator.DIAGNOSTICS)
                        .stream().filter(item -> item.severity() == Severity.ERROR)
                        .map(item -> Objects.requireNonNull(item.code(), "code").id()).toList());
    }

    /**
     * Checks a function of a file with the marker {@code #xini 1.1}.
     *
     * @param declarations item declarations placed before the function
     * @param parameters the parameter list without parentheses
     * @param result the result type
     * @param body the statements and tail of the body
     * @return the outcome
     */
    @NotNull
    static Outcome newer(@NotNull final String declarations, @NotNull final String parameters,
                         @NotNull final String result, @NotNull final String body) {
        return run(wrap(declarations, parameters, result, body).replace("#xini 1\n", "#xini 1.1\n"), NAME);
    }

    /**
     * Checks one function of a text with the default budget.
     *
     * @param source the complete source text
     * @param function the function name
     * @return the outcome
     */
    @NotNull
    static Outcome run(@NotNull final String source, @NotNull final String function) {
        return check(prepare(source, function, Budget.builder().build()));
    }

    /**
     * Checks one function of the root file of several files with the default budget.
     *
     * @param files file names and texts
     * @param root name of the root file
     * @param function the function name
     * @return the outcome
     */
    @NotNull
    static Outcome run(@NotNull final Map<String, String> files, @NotNull final String root,
                       @NotNull final String function) {
        return check(prepare(files, root, function, Budget.builder().build()));
    }

    /**
     * Checks a prepared function with a new checker.
     *
     * @param prepared the prepared function
     * @return the outcome
     */
    @NotNull
    static Outcome check(@NotNull final Prepared prepared) {
        final HirFunction checked = TypeChecker.create(prepared.environment())
                .checkFunction(prepared.item(), prepared.declaration());
        return new Outcome(checked, prepared.reported());
    }

    /**
     * Checks the body of the wrapped function as the body of a value or a check.
     *
     * @param kind the kind of the body
     * @param declarations item declarations placed before the function
     * @param expected the expectation
     * @param body the statements and tail of the body
     * @return the body and the diagnostics
     */
    @NotNull
    static BodyOutcome value(@NotNull final BodyKind kind, @NotNull final String declarations,
                             @NotNull final Expectation<CheckType> expected, @NotNull final String body) {
        final Prepared prepared = prepare(wrap(declarations, "", "int", body), NAME, Budget.builder().build());
        final BlockExprView block = Objects.requireNonNull(prepared.declaration().block(), "block");
        final CheckedBody checked = TypeChecker.create(prepared.environment()).checkBody(kind, block.statements(),
                block.tail(), block.syntax().span(), expected);
        return new BodyOutcome(checked, prepared.reported());
    }

    /**
     * Everything the check of a value or a check produced.
     *
     * @param body the checked body
     * @param diagnostics the diagnostics in report order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BodyOutcome(@NotNull CheckedBody body, @NotNull List<Reported> diagnostics) {

        /**
         * Lists the codes in report order.
         *
         * @return the code identifiers
         */
        @NotNull
        List<String> codes() {
            return this.diagnostics.stream().map(Reported::code).toList();
        }

        /**
         * Lists the codes that are errors or bugs, in report order.
         *
         * @return the code identifiers of errors
         */
        @NotNull
        List<String> errors() {
            return this.diagnostics.stream().filter(item -> !item.severity().equals("WARNING"))
                    .map(Reported::code).toList();
        }
    }

    /**
     * Checks one method with the default budget.
     *
     * @param declarations declarations that hold the type and its methods
     * @param owner the name of the struct or enum
     * @param index the position of the method among all functions of the text
     * @return the method and the diagnostics
     */
    @NotNull
    static MethodOutcome method(@NotNull final String declarations, @NotNull final String owner, final int index) {
        final Prepared prepared = prepare(wrap(declarations, "", "int", "0"), NAME, Budget.builder().build());
        return new MethodOutcome(TypeChecker.create(prepared.environment()).checkMethod(
                item(prepared, owner, XiniNamespace.TYPE), functions(prepared).get(index)), prepared.reported());
    }

    /**
     * Everything the check of a method produced.
     *
     * @param method the checked method
     * @param diagnostics the diagnostics in report order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MethodOutcome(@NotNull HirMethod method, @NotNull List<Reported> diagnostics) {

        /**
         * Lists the codes in report order.
         *
         * @return the code identifiers
         */
        @NotNull
        List<String> codes() {
            return this.diagnostics.stream().map(Reported::code).toList();
        }
    }

    /**
     * Finds an item of the file of a prepared function.
     *
     * @param prepared the prepared function
     * @param name the name
     * @param namespace the namespace
     * @return the item
     */
    @NotNull
    static XiniSymbol.Item item(@NotNull final Prepared prepared, @NotNull final String name,
                                @NotNull final XiniNamespace namespace) {
        final ScriptScopes.Lookup lookup = prepared.environment().scopes().resolve(prepared.item().file(), name,
                namespace);
        return (XiniSymbol.Item) ((Resolution.Found<XiniSymbol>) lookup.resolution()).symbol();
    }

    /**
     * Lists every function declaration of the text of a prepared function, methods included.
     *
     * @param prepared the prepared function
     * @return the declarations in source order
     */
    @NotNull
    static List<FnDeclView> functions(@NotNull final Prepared prepared) {
        SyntaxNode root = prepared.declaration().syntax();
        while (root.parent() != null) {
            root = root.parent();
        }
        final List<FnDeclView> result = new ArrayList<>();
        for (final SyntaxNode node : root.descendants()) {
            if (ScriptItemView.TYPE.cast(node) instanceof final FnDeclView function) {
                result.add(function);
            }
        }
        return result;
    }

    /**
     * Checks a wrapped body with the default budget.
     *
     * @param parameters the parameter list
     * @param result the result type
     * @param body the body text
     * @return the outcome
     */
    @NotNull
    static Outcome body(@NotNull final String parameters, @NotNull final String result,
                        @NotNull final String body) {
        return run(wrap("", parameters, result, body), NAME);
    }

    /**
     * Checks a wrapped body next to other declarations.
     *
     * @param declarations item declarations placed before the function
     * @param parameters the parameter list
     * @param result the result type
     * @param body the body text
     * @return the outcome
     */
    @NotNull
    static Outcome bodyWith(@NotNull final String declarations, @NotNull final String parameters,
                            @NotNull final String result, @NotNull final String body) {
        return run(wrap(declarations, parameters, result, body), NAME);
    }

    /**
     * Reduces diagnostics to comparable values.
     *
     * @param source the source text that the offsets refer to
     * @param diagnostics the diagnostics
     * @return the reduced diagnostics
     */
    @NotNull
    static List<Reported> reduce(@NotNull final String source, @NotNull final List<Diagnostic> diagnostics) {
        final List<Reported> result = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            final int offset = diagnostic.anchorSpan().start();
            int line = 1;
            int column = 1;
            for (int index = 0; index < offset && index < source.length(); index++) {
                if (source.charAt(index) == '\n') {
                    line++;
                    column = 1;
                } else {
                    column++;
                }
            }
            result.add(new Reported(diagnostic.code() == null ? "BUG" : diagnostic.code().id(),
                    diagnostic.severity().name(), line, column,
                    diagnostic.message().toPlainString(),
                    diagnostic.notes().stream().filter(note -> note.kind() == NoteKind.HELP)
                            .map(note -> note.message().toPlainString()).toList(), diagnostic.suggestions()));
        }
        return result;
    }
}
