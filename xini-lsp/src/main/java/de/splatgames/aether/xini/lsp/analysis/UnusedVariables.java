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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Makes the changes that remove unused variables, for {@link UnusedNames}.
 *
 * <p>Only a variable that a {@code let} declares alone is removed. Its value goes with it only when nothing can happen
 * while it is computed: literals, plain names, closures, and lists, tuples and structures of these. Anything else can
 * fail or do something, so only the name goes and the value stays as a statement. There is no change where something
 * assigns the variable. Whether the rest of the file still means the same is not known here; see {@link ChangeProof}.
 *
 * <h2>Thread safety</h2>
 * An instance serves one call on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UnusedVariables {

    /**
     * What has a block of its own, whose braces are never a map.
     */
    @NotNull
    private static final Set<SyntaxKind> BODIES = Set.of(XiniKind.FN_DECL.kind(), XiniKind.IF_ARM.kind(),
            XiniKind.WHILE_EXPR.kind(), XiniKind.FOR_EXPR.kind(), XiniKind.LOOP_EXPR.kind());

    /**
     * What begins an expression that ends with a block.
     */
    @NotNull
    private static final Set<String> BLOCK_STARTS = Set.of("{", "if", "match", "for", "while", "loop");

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
     * The {@code let} statements of the checked bodies by their start.
     */
    @NotNull
    private final Map<Integer, HirStmt.Let> lets;

    /**
     * The places of the names in expressions, by name.
     */
    @NotNull
    private final Map<String, TreeSet<Integer>> names = new HashMap<>();

    /**
     * Called for every step, so the caller can observe cancellation.
     */
    @NotNull
    private final Runnable poll;

    /**
     * Creates the changes for one file.
     *
     * @param text the text of the file
     * @param tree the root of the file's script syntax
     * @param lets the {@code let} statements of the checked bodies by their start
     * @param poll called for every step
     */
    UnusedVariables(@NotNull final String text, @NotNull final SyntaxNode tree,
                    @NotNull final Map<Integer, HirStmt.Let> lets, @NotNull final Runnable poll) {
        this.text = text;
        this.tree = tree;
        this.lets = lets;
        this.poll = poll;
        for (final SyntaxToken token : tree.descendantTokens()) {
            poll.run();
            final SyntaxNode parent = token.parent();
            if (parent.kind().equals(XiniKind.NAME_EXPR.kind()) || parent.kind().equals(XiniKind.FIELD_INIT.kind())) {
                this.names.computeIfAbsent(ScriptIdentifiers.normalize(token.text()), _ -> new TreeSet<>())
                        .add(token.span().start());
            }
        }
    }

    /**
     * Makes the change that removes a variable.
     *
     * @param span the span of its name in the declaration
     * @return the change, or {@code null} where it could be wrong
     */
    @Nullable
    Suggestion removal(@NotNull final Span span) {
        final SyntaxToken name = this.tree.tokenAtOffset(span.start()).right();
        final SyntaxNode pattern = name == null ? null : name.parent();
        final SyntaxNode statement = pattern == null ? null : pattern.parent();
        if (statement == null || !pattern.kind().equals(XiniKind.BINDING_PATTERN.kind())
                || !statement.kind().equals(XiniKind.LET_STMT.kind())
                || new BindingPatternView(pattern).subPattern() != null) {
            return null;
        }
        final HirStmt.Let checked = this.lets.get(statement.span().start());
        final SyntaxNode block = statement.parent();
        if (checked == null || block == null || this.isNamed(name.text(), statement.span().end(), block.span().end())) {
            return null;
        }
        final BodyUses value = BodyUses.of(checked.value(), new HashSet<>(), new HashMap<>(), this.poll);
        if (value.hasError()) {
            return null;
        }
        final String title = " `" + ScriptIdentifiers.normalize(name.text()) + "`";
        if (!this.isPlain(checked.value())) {
            return TextFixes.likely("Remove unused variable" + title + " but keep its value",
                    this.unnamed(statement, name, checked.value()).toArray(TextEdit[]::new));
        }
        if (!isSpare(statement, block)) {
            return null;
        }
        final List<TextEdit> edits = SourceRemoval.of(this.text, List.of(statement.span()));
        return edits.isEmpty() ? null : TextFixes.likely("Remove unused variable" + title,
                edits.toArray(TextEdit[]::new));
    }

    /**
     * Reports whether an expression has a name between two offsets.
     *
     * @param name the name
     * @param start the first offset
     * @param end the end
     * @return whether one has it, whatever it stands for there
     */
    private boolean isNamed(@NotNull final String name, final int start, final int end) {
        final TreeSet<Integer> places = this.names.get(ScriptIdentifiers.normalize(name));
        final Integer next = places == null ? null : places.ceiling(start);
        return next != null && next < end;
    }

    /**
     * Reports whether nothing can happen while a value is computed.
     *
     * @param value the checked value
     * @return whether it is made of literals, names and closures only
     */
    private boolean isPlain(@NotNull final HirExpr value) {
        final ArrayDeque<HirExpr> open = new ArrayDeque<>(List.of(value));
        while (!open.isEmpty()) {
            this.poll.run();
            switch (open.pop()) {
                case final HirExpr.Literal _, final HirExpr.Unit _, final HirExpr.Local _,
                        final HirExpr.FunctionValue _, final HirExpr.Closure _ -> {
                    // the body of a closure runs only when somebody calls it
                }
                case final HirExpr.Unary unary when unary.operand() instanceof HirExpr.Literal -> {
                    // the checker has refused a literal without an opposite
                }
                case final HirExpr.ListOf list -> list.elements().forEach(open::push);
                case final HirExpr.TupleOf tuple -> tuple.elements().forEach(open::push);
                case final HirExpr.MapOf map when map.entries().size() <= 1 -> map.entries().forEach(entry -> {
                    // two entries can have the same key, which fails
                    open.push(entry.key());
                    open.push(entry.value());
                });
                case final HirExpr.OptionalOf optional -> {
                    if (optional.value() != null) {
                        open.push(optional.value());
                    }
                }
                case final HirExpr.ResultOf result -> open.push(result.value());
                case final HirExpr.StructOf struct -> {
                    struct.fields().forEach(field -> open.push(field.value()));
                    if (struct.base() != null) {
                        open.push(struct.base());
                    }
                }
                case final HirExpr.VariantOf variant -> variant.fields().forEach(field -> open.push(field.value()));
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Takes the name from a statement and leaves the value.
     *
     * <p>A call without a result becomes a statement of its own. Any other value would then be reported as unused, so
     * it is given to {@code _}, which also keeps a written type.
     *
     * @param statement the {@code let} statement
     * @param name the name in it
     * @param value the checked value
     * @return the edits
     */
    @NotNull
    private List<TextEdit> unnamed(@NotNull final SyntaxNode statement, @NotNull final SyntaxToken name,
                             @NotNull final HirExpr value) {
        final LetStmtView let = new LetStmtView(statement);
        final int start = statement.span().start();
        final SyntaxNode written = let.value() == null ? null : let.value().syntax();
        final CheckType.Form form = value.type().form();
        if (let.type() == null && written != null && (form == CheckType.Form.UNIT || form == CheckType.Form.NEVER)
                && (written.kind().equals(XiniKind.CALL_EXPR.kind())
                || written.kind().equals(XiniKind.METHOD_CALL_EXPR.kind())) && !startsWithBlock(written)) {
            final String front = this.text.substring(start, written.span().start());
            if (!front.contains("//") && !front.contains("/*")) {
                return List.of(TextEdit.replace(Span.of(name.span().unit(), start, written.span().start()), ""));
            }
        }
        final SyntaxToken mutable = let.isMutable() ? wordBefore(name) : null;
        if (mutable == null || !mutable.text().equals("mut")) {
            return List.of(TextEdit.replace(name.span(), "_"));
        }
        int end = mutable.span().end();
        while (end < name.span().start() && Character.isWhitespace(this.text.charAt(end))) {
            end++;
        }
        final int first = mutable.span().start();
        return end == name.span().start()
                ? List.of(TextEdit.replace(Span.of(name.span().unit(), first, name.span().end()), "_"))
                : List.of(TextEdit.replace(Span.of(name.span().unit(), first, end), ""),
                        TextEdit.replace(name.span(), "_"));
    }

    /**
     * Finds the word {@code mut} in front of a name, with comments between them or not.
     *
     * @param name the name
     * @return the word, or {@code null} when another one stands there
     */
    @Nullable
    private static SyntaxToken wordBefore(@NotNull final SyntaxToken name) {
        SyntaxToken before = name.previousToken();
        while (before != null && (before.text().isEmpty()
                || !Character.isUnicodeIdentifierStart(before.text().codePointAt(0)))) {
            before = before.previousToken();
        }
        return before != null && before.text().equals("mut") ? before : null;
    }

    /**
     * Reports whether an expression begins with something that would be a statement of its own at the start of a line.
     *
     * @param expression the expression
     * @return whether its first word has a block, or its first sign opens one
     */
    private static boolean startsWithBlock(@NotNull final SyntaxNode expression) {
        final SyntaxToken first = expression.firstToken();
        return first == null || BLOCK_STARTS.contains(first.text());
    }

    /**
     * Reports whether a block still means the same without a statement.
     *
     * @param statement the statement
     * @param block the block around it
     * @return whether it does; without its only statement, a pair of braces can become an empty map
     */
    private static boolean isSpare(@NotNull final SyntaxNode statement, @NotNull final SyntaxNode block) {
        final SyntaxNode parent = block.parent();
        int others = 0;
        for (final SyntaxNode child : block.children()) {
            others += child.span().equals(statement.span()) ? 0 : 1;
        }
        if (others == 0) {
            final SyntaxKind kind = parent == null || !block.kind().equals(XiniKind.BLOCK_EXPR.kind()) ? null
                    : parent.kind();
            if (kind == null || !BODIES.contains(kind)) {
                return false;
            }
        }
        final SyntaxToken last = statement.lastToken();
        final SyntaxToken behind = last == null ? null : last.nextToken();
        final SyntaxToken first = statement.firstToken();
        final SyntaxToken before = first == null ? null : first.previousToken();
        // without the statement, a bracket or a sign would continue the expression in front of it
        return behind == null || before == null || !before.text().equals("}")
                || behind.text().equals("}") || Character.isUnicodeIdentifierStart(behind.text().codePointAt(0));
    }
}
