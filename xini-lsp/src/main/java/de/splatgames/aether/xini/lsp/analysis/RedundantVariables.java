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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the local variables whose value only goes back in the next statement, as in
 * {@code let coins = kills * 25; return coins;}.
 *
 * <p>The change that each hint carries takes away what stands around the value and leaves the value itself, so its
 * lines keep their layout and no text of the file is copied into the change. {@link ProvenActions} offers it after
 * {@link ChangeProof} has loaded the changed file.
 *
 * <p>There is no hint where the variable may do more than that. Its written type may decide the type of the value, as
 * in {@code let x: long = 5}, or a comment may stand beside it. A document with an error has no hints, because what it
 * uses is not known. At a key, a value that is only a {@code #define} constant becomes part of the data with the
 * change, and no script computes it any more.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RedundantVariables {

    /**
     * Title of the change.
     */
    static final String TITLE = "Inline variable";

    /**
     * Number of steps between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * What stands between a value and the next statement when there is no comment and no directive.
     */
    @NotNull
    private static final Pattern BETWEEN = Pattern.compile("\\s*;\\s*");

    /**
     * What stands between a value and its return when there is no comment and no bracket.
     */
    @NotNull
    private static final Pattern RETURN = Pattern.compile("return\\s+");

    /**
     * A comment behind a statement in its line.
     */
    @NotNull
    private static final Pattern COMMENT_BEHIND = Pattern.compile("[ \\t]*;?[ \\t]*/[/*]");

    /**
     * What begins an expression that ends with a block.
     */
    @NotNull
    private static final Set<String> BLOCK_STARTS = Set.of("{", "if", "match", "for", "while", "loop");

    /**
     * The expressions that are a block, or end with one, as a whole.
     */
    @NotNull
    private static final Set<SyntaxKind> BLOCKS = Set.of(XiniKind.BLOCK_EXPR.kind(), XiniKind.IF_EXPR.kind(),
            XiniKind.MATCH_EXPR.kind(), XiniKind.LOOP_EXPR.kind());

    /**
     * The types that a value has when nothing else is wanted.
     */
    @NotNull
    private static final Set<CheckType> PLAIN = Set.of(CheckType.INT, CheckType.STRING, CheckType.BOOLEAN);

    /**
     * The load of the check.
     */
    @NotNull
    private final XiniEditorLoad load;

    /**
     * The text of the file.
     */
    @NotNull
    private final String text;

    /**
     * The root of the file's script syntax.
     */
    @NotNull
    private final SyntaxNode tree;

    /**
     * Steps since the start, for the cancellation polls.
     */
    private int steps;

    /**
     * Creates the search in one document.
     *
     * @param load load of the check
     * @param document the root document of the load
     */
    private RedundantVariables(@NotNull final XiniEditorLoad load, @NotNull final XiniDocument document) {
        this.load = load;
        this.text = document.unit().text().asString();
        final SyntaxTree script = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, load.rootFile()).tree();
        this.tree = (script == null ? document.syntax() : script).root();
    }

    /**
     * Returns one {@code XINI7206} hint for every redundant variable of the root document.
     *
     * @param load load of the check
     * @param reported the diagnostics of the check that the editor shows
     * @return hints at the names, ascending, in the model's unit of the root document
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> hints(@NotNull final XiniEditorLoad load, @NotNull final List<Diagnostic> reported) {
        final XiniDocument document = Objects.requireNonNull(load, "load").graph().root();
        if (document == null || !document.text().contains("let")
                || UnusedNames.hasError(document.unit().id(), Objects.requireNonNull(reported, "reported"), false)) {
            return List.of();
        }
        final RedundantVariables variables = new RedundantVariables(load, document);
        final List<Diagnostic> hints = new ArrayList<>();
        for (final HirExpr body : UnusedNames.bodies(load)) {
            final List<HirExpr.Block> blocks = new ArrayList<>();
            final BodyUses uses = BodyUses.of(body, new HashSet<>(), new HashMap<>(), variables::poll, node -> {
                if (node instanceof final HirExpr.Block block) {
                    blocks.add(block);
                }
            });
            if (uses.hasError()) {
                continue;
            }
            for (final HirExpr.Block block : blocks) {
                final Diagnostic hint = variables.hint(block);
                if (hint != null) {
                    hints.add(hint);
                }
            }
        }
        hints.sort(Comparator.comparingInt(hint -> hint.labels().getFirst().span().start()));
        return hints;
    }

    /**
     * Counts a step and observes cancellation now and then.
     */
    private void poll() {
        if (this.steps++ % POLL_INTERVAL == 0) {
            this.load.cancellation().checkCancelled();
        }
    }

    /**
     * Looks at the end of one block.
     *
     * <p>A variable that is declared last but one can only be used in the last statement, so the shape of that decides.
     *
     * @param block the block
     * @return the hint, or {@code null} when the block does not end with a redundant variable
     */
    @Nullable
    private Diagnostic hint(@NotNull final HirExpr.Block block) {
        final List<HirStmt> statements = block.statements();
        final HirExpr last;
        final int index;
        if (block.tail() != null) {
            last = block.tail();
            index = statements.size() - 1;
        } else {
            last = !statements.isEmpty() && statements.getLast() instanceof final HirStmt.Expr end
                    && end.expression() instanceof HirExpr.Return ? end.expression() : null;
            index = statements.size() - 2;
        }
        if (last == null || index < 0 || !(statements.get(index) instanceof final HirStmt.Let let)) {
            return null;
        }
        final boolean isReturned = last instanceof HirExpr.Return;
        final HirExpr used = last instanceof final HirExpr.Return back ? back.value() : last;
        return used instanceof final HirExpr.Local use && use.local().equals(let.local())
                ? this.hint(let, last.span().start(), use.span(), isReturned) : null;
    }

    /**
     * Looks at the text of a variable whose value goes back in the next statement.
     *
     * @param let the checked statement
     * @param next where the next statement begins
     * @param use the span of the name in the next statement
     * @param isReturned whether the next statement has the word {@code return}
     * @return the hint, or {@code null} when the variable does more than to hand its value back
     */
    @Nullable
    private Diagnostic hint(@NotNull final HirStmt.Let let, final int next, @NotNull final Span use,
                            final boolean isReturned) {
        final SyntaxNode statement = this.statement(let.span().start());
        final LetStmtView view = statement == null ? null : new LetStmtView(statement);
        if (view == null || view.value() == null || view.pattern() == null
                || !view.pattern().syntax().kind().equals(XiniKind.BINDING_PATTERN.kind())
                || new BindingPatternView(view.pattern().syntax()).subPattern() != null) {
            return null;
        }
        final Span value = view.value().syntax().span();
        final int start = statement.span().start();
        final String word = this.text.substring(next, use.start());
        if (hasComment(this.text.substring(start, value.start()))
                || !BETWEEN.matcher(this.text.substring(value.end(), next)).matches()
                || (isReturned ? !RETURN.matcher(word).matches() : !word.isEmpty())
                || hasCommentBehind(this.text, use.end())
                || view.type() != null && !isFixed(let.value())
                || !isReturned && !canStandAlone(statement, view.value().syntax())) {
            return null;
        }
        final SyntaxToken name = new BindingPatternView(view.pattern().syntax()).nameToken();
        if (name == null) {
            return null;
        }
        final List<TextEdit> edits = List.of(
                TextEdit.replace(Span.of(value.unit(), start, value.start()), isReturned ? "return " : ""),
                TextEdit.replace(Span.of(value.unit(), value.end(), use.end()), ""));
        return Diagnostic.builder(XiniLspCodes.REDUNDANT_VARIABLE,
                        XiniLspCodes.REDUNDANT_VARIABLE.message(Arg.code("name", name.text())))
                .primary(name.span(), null)
                .suggest(TextFixes.likely(TITLE, edits.toArray(TextEdit[]::new)))
                .build();
    }

    /**
     * Finds the statement that begins at an offset.
     *
     * @param offset the offset
     * @return the {@code let} statement, or {@code null} when none begins there
     */
    @Nullable
    private SyntaxNode statement(final int offset) {
        final SyntaxToken first = this.tree.tokenAtOffset(offset).right();
        final SyntaxNode statement = first == null ? null : first.parent();
        return statement != null && statement.kind().equals(XiniKind.LET_STMT.kind())
                && statement.span().start() == offset ? statement : null;
    }

    /**
     * Reports whether a comment stands behind a statement in its line.
     *
     * @param text the text of the file
     * @param end the end of the statement, with its semicolon or without it
     * @return whether one does
     */
    static boolean hasCommentBehind(@NotNull final String text, final int end) {
        return COMMENT_BEHIND.matcher(text).region(end, text.length()).lookingAt();
    }

    /**
     * Reports whether a piece of script has a comment.
     *
     * @param part the text, without a string in it
     * @return whether one begins in it
     */
    static boolean hasComment(@NotNull final String part) {
        return part.contains("//") || part.contains("/*");
    }

    /**
     * Reports whether a value can be the last expression of its block as it is written.
     *
     * @param statement the statement that has the value now
     * @param value the value
     * @return whether it neither ends early at a block of its own nor continues the expression in front of it
     */
    private static boolean canStandAlone(@NotNull final SyntaxNode statement, @NotNull final SyntaxNode value) {
        final SyntaxToken first = value.firstToken();
        if (first == null || first.text().isEmpty()
                || BLOCK_STARTS.contains(first.text()) && !BLOCKS.contains(value.kind())) {
            return false;
        }
        final SyntaxToken let = statement.firstToken();
        final SyntaxToken before = let == null ? null : let.previousToken();
        final int sign = first.text().codePointAt(0);
        return before == null || !before.text().equals("}") || Character.isLetterOrDigit(sign) || sign == '_'
                || sign == '"';
    }

    /**
     * Reports whether a value has its type without the one that is written at its variable.
     *
     * <p>A number without a unit, a list and {@code None} take the type that is wanted where they stand, also when
     * only a part of them is read, as in {@code [1, 2][0]}. A variable with a written type may be there for just that,
     * also where the next place wants the same type.
     *
     * @param value the checked value
     * @return whether nothing but the value decides its type; {@code false} where that is not certain
     */
    private boolean isFixed(@NotNull final HirExpr value) {
        final ArrayDeque<HirExpr> open = new ArrayDeque<>(List.of(value));
        while (!open.isEmpty()) {
            this.poll();
            switch (open.pop()) {
                case final HirExpr.Local _, final HirExpr.Constant _, final HirExpr.KeyRead _, final HirExpr.Call _,
                        final HirExpr.CallMethod _, final HirExpr.CallHost _, final HirExpr.Interpolation _,
                        final HirExpr.StructOf _ -> {
                    return true;
                }
                case final HirExpr.Field field -> open.push(field.receiver());
                case final HirExpr.Index index -> open.push(index.receiver());
                case final HirExpr.Literal literal -> {
                    if (PLAIN.contains(literal.type())) {
                        return true;
                    }
                }
                case final HirExpr.CallBuiltin call when call.typeArgument() == null -> {
                    if (PLAIN.contains(call.type())) {
                        return true;
                    }
                    call.arguments().stream().filter(argument -> argument.type().equals(call.type()))
                            .forEach(open::push);
                }
                case final HirExpr.Unary unary -> open.push(unary.operand());
                case final HirExpr.Binary binary -> {
                    if (binary.type().equals(CheckType.BOOLEAN)) {
                        return true;
                    }
                    for (final HirExpr operand : List.of(binary.left(), binary.right())) {
                        if (operand.type().equals(binary.type())) {
                            open.push(operand);
                        }
                    }
                }
                default -> {
                    // the wanted type may have decided it
                }
            }
        }
        return false;
    }
}
