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
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Makes the changes that remove unused variables, for {@link UnusedNames}.
 *
 * <p>Only a variable that a {@code let} declares alone is removed. When its value can do more than be computed, such as
 * fail or write a message, only the name goes and the value stays as a statement. There is no change where the rest of
 * the file could need the variable: something assigns it, or its value decides the type of another variable.
 *
 * <h2>Thread safety</h2>
 * An instance serves one call on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UnusedVariables {

    /**
     * Something in a value whose type can depend on what is done with the variable.
     */
    @NotNull
    private static final Pattern OPEN_TYPE =
            Pattern.compile("\\bNone\\b|\\bOk\\b|\\bErr\\b|\\[\\s*]|\\{\\s*}|\\||[0-9_]{10}");

    /**
     * What has a block of its own, whose braces are never a map.
     */
    @NotNull
    private static final Set<SyntaxKind> BODIES = Set.of(XiniKind.FN_DECL.kind(), XiniKind.IF_ARM.kind(),
            XiniKind.WHILE_EXPR.kind(), XiniKind.FOR_EXPR.kind(), XiniKind.LOOP_EXPR.kind());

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
     * The {@code let} statements by their variable.
     */
    @NotNull
    private final Map<LocalId, HirStmt.Let> byLocal = new HashMap<>();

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
        lets.values().forEach(let -> this.byLocal.put(let.local(), let));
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
        if (value.hasError() || this.decidesType(value)) {
            return null;
        }
        final String title = " `" + ScriptIdentifiers.normalize(name.text()) + "`";
        if (value.acts()) {
            return TextFixes.likely("Remove only the name" + title + ", its value still runs",
                    this.unnamed(statement, name, checked.value()));
        }
        if (!isSpare(statement, block)) {
            return null;
        }
        final List<TextEdit> edits = SourceRemoval.of(this.text, List.of(statement.span()));
        return edits.isEmpty() ? null : TextFixes.likely("Remove the variable" + title,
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
     * Reports whether the type of another variable can come from the use in a value.
     *
     * @param value what the value uses
     * @return whether it can
     */
    private boolean decidesType(@NotNull final BodyUses value) {
        for (final LocalId local : value.read()) {
            this.poll.run();
            final HirStmt.Let let = this.byLocal.get(local);
            if (let == null) {
                continue;
            }
            final SyntaxToken word = this.tree.tokenAtOffset(let.span().start()).right();
            final SyntaxNode statement = word == null ? null : word.parent();
            if (statement == null || !statement.kind().equals(XiniKind.LET_STMT.kind())
                    || new LetStmtView(statement).type() == null
                    && OPEN_TYPE.matcher(statement.text()).find()) {
                return true;
            }
        }
        return false;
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
     * @return the edit
     */
    @NotNull
    private TextEdit unnamed(@NotNull final SyntaxNode statement, @NotNull final SyntaxToken name,
                             @NotNull final HirExpr value) {
        final LetStmtView let = new LetStmtView(statement);
        final int start = statement.span().start();
        final SyntaxNode written = let.value() == null ? null : let.value().syntax();
        final CheckType.Form form = value.type().form();
        if (let.type() == null && written != null && (form == CheckType.Form.UNIT || form == CheckType.Form.NEVER)
                && (written.kind().equals(XiniKind.CALL_EXPR.kind())
                || written.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()))) {
            final String front = this.text.substring(start, written.span().start());
            if (!front.contains("//") && !front.contains("/*")) {
                return TextEdit.replace(Span.of(name.span().unit(), start, written.span().start()), "");
            }
        }
        final SyntaxToken before = name.previousToken();
        final boolean mutable = let.isMutable() && before != null
                && this.text.substring(before.span().end(), name.span().start()).isBlank();
        return TextEdit.replace(mutable ? Span.of(name.span().unit(), before.span().start(), name.span().end())
                : name.span(), "_");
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
