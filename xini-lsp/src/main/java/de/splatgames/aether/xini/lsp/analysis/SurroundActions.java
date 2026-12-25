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

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offers to put selected statements of a script into an {@code if}, whose condition the user has yet to write.
 *
 * <p>The selection has to hold whole statements of one block or of one computed value; blanks and comments around them
 * may be selected too. The change is loaded in memory first and offered only without a new message, so that no block
 * loses its value. It is not offered either when a statement behind the selection has a name that the selection
 * declares.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SurroundActions {

    /**
     * Blanks and whole comments.
     */
    @NotNull
    private static final Pattern FILLER = Pattern.compile("(?:\\s++|//[^\r\n]*+|/\\*(?s:.*?)\\*/)*+");

    /**
     * The end of a line.
     */
    @NotNull
    private static final Pattern LINE_END = Pattern.compile("\r\n|\n|\r");

    /**
     * How the new statement begins.
     */
    private static final String HEAD = "if " + ChangeProof.TODO + " {";

    /**
     * Not instantiable.
     */
    private SurroundActions() {
    }

    /**
     * Offers the changes for a selection.
     *
     * @param context the context of the request
     * @param proof the checks of the request
     * @param selection the selection
     * @return the change, or an empty list when the selection holds anything but whole statements
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final TextRange selection) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        final String text = context.text().asString();
        int start = Objects.requireNonNull(selection, "selection").start();
        int end = Math.min(selection.end(), text.length());
        while (start < end && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        if (start >= end || !proof.time().isChecked()) {
            return List.of();
        }
        final TextRange part = TextRange.of(start, end);
        final List<TextEdit> edits = holdsStatements(root(proof), text, part) ? edits(context, text, part) : null;
        if (edits == null || !proof.isHarmless(edits)) {
            return List.of();
        }
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final TextEdit one : edits) {
            final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                    TextRange.of(one.span().start(), one.span().end()), one.replacement());
        }
        return List.of(CodeAction.of("Surround with 'if'", CodeActionKind.REFACTOR_REWRITE, edit.build()));
    }

    /**
     * Finds the syntax of the scripts.
     *
     * @param proof the load of the request
     * @return the root, or {@code null} for a file that could not be loaded or runs no scripts
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static SyntaxNode root(@NotNull final ChangeProof proof) {
        final XiniEditorLoad load = proof.load();
        final XiniDocument document = load.isLoaded() ? load.graph().root() : null;
        final SyntaxTree tree = document == null ? null
                : load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, load.rootFile()).tree();
        return tree == null ? null : tree.root();
    }

    /**
     * Reports whether a part of the text is made of whole statements of one block.
     *
     * @param root the syntax of the scripts, or {@code null}
     * @param text the text of the editor
     * @param part the part, without blanks at its ends
     * @return whether it is, with nothing else in it but comments
     */
    private static boolean holdsStatements(@Nullable final SyntaxNode root, @NotNull final String text,
                                           @NotNull final TextRange part) {
        final Matcher filler = FILLER.matcher(text).region(part.start(), part.end());
        final int first = filler.lookingAt() ? filler.end() : part.start();
        final SyntaxToken token = root == null || first >= part.end() ? null
                : root.tokenAtOffset(first).preferRight();
        SyntaxNode block = token == null ? null : token.parent();
        while (block != null && !isAround(block, first, part.end())) {
            block = block.parent();
        }
        int next = first;
        for (final SyntaxNode child : block == null ? List.<SyntaxNode>of() : block.children()) {
            final TextRange range = child.range();
            if (range.end() <= part.start() || range.start() >= part.end()) {
                continue;
            }
            // a text of more than one line would change with its indentation
            if (range.start() != next || range.end() > part.end() || hasLongText(child)) {
                return false;
            }
            next = filler.region(range.end(), part.end()).lookingAt() ? filler.end() : range.end();
        }
        return block != null && next == part.end() && !takesName(block, part);
    }

    /**
     * Reports whether a node is a block or the script of a computed value with a place in it.
     *
     * @param node the node
     * @param first where the first statement starts
     * @param end where the place ends
     * @return whether it holds statements and the place is one of its parts; a script has no brackets of its own
     */
    private static boolean isAround(@NotNull final SyntaxNode node, final int first, final int end) {
        final TextRange range = node.range();
        return range.end() >= end && (range.start() < first && node.kind().equals(XiniKind.BLOCK_EXPR.kind())
                || range.start() <= first && node.kind().equals(XiniKind.SCRIPT_BODY.kind()));
    }

    /**
     * Reports whether a name that the statements declare stands behind them in the block.
     *
     * <p>In the {@code if} its variable is out of reach there. The name can then mean another variable, a parameter or
     * a constant, and no message says so.
     *
     * @param block the block
     * @param part the statements
     * @return whether one of the names is used there, or declared once more
     */
    private static boolean takesName(@NotNull final SyntaxNode block, @NotNull final TextRange part) {
        final Set<String> names = new HashSet<>();
        for (final SyntaxNode child : block.children()) {
            final PatternView pattern = child.range().start() >= part.start() && child.range().end() <= part.end()
                    && child.kind().equals(XiniKind.LET_STMT.kind()) ? new LetStmtView(child).pattern() : null;
            if (pattern == null) {
                continue;
            }
            // the names of types and fields in a pattern count too, which only leaves out more
            for (final SyntaxToken token : pattern.syntax().descendantTokens()) {
                if (token.kind().equals(XiniKind.IDENT.kind())) {
                    final boolean _ = names.add(ScriptIdentifiers.normalize(token.text()));
                }
            }
        }
        SyntaxToken token = names.isEmpty() ? null : block.firstToken();
        SyntaxToken previous = null;
        while (token != null && token.range().start() < block.range().end()) {
            if (token.range().start() >= part.end() && token.kind().equals(XiniKind.IDENT.kind())
                    && (previous == null || !previous.kind().equals(XiniKind.DOT.kind()))
                    && names.contains(ScriptIdentifiers.normalize(token.text()))) {
                return true;
            }
            previous = token;
            token = token.nextToken();
        }
        return false;
    }

    /**
     * Reports whether a text of more than one line stands in a statement.
     *
     * @param statement the statement
     * @return whether one of its tokens but a comment goes over the end of a line
     */
    private static boolean hasLongText(@NotNull final SyntaxNode statement) {
        SyntaxToken token = statement.firstToken();
        while (token != null && token.range().start() < statement.range().end()) {
            if (LINE_END.matcher(token.text()).find()) {
                return true;
            }
            token = token.nextToken();
        }
        return false;
    }

    /**
     * Writes the {@code if} around the statements.
     *
     * @param context the context of the request
     * @param text the text of the editor
     * @param part the statements
     * @return the edits, or {@code null} when a comment that is only selected in part goes on behind the statements
     */
    @Nullable
    private static List<TextEdit> edits(@NotNull final FeatureContext context, @NotNull final String text,
                                        @NotNull final TextRange part) {
        final int line = MistakeFixes.lineStart(text, part.start());
        final String indentation = text.substring(line, part.start());
        final int lineEnd = TextFixes.lineEnd(text, part.end());
        final String behind = text.substring(part.end(), lineEnd);
        if (text.substring(MistakeFixes.lineStart(text, part.end()), part.end()).contains("//") && !behind.isBlank()) {
            return null;
        }
        if (!indentation.isBlank() || !behind.isBlank()) {
            return List.of(insert(context, part.start(), HEAD + " "), insert(context, part.end(), " }"));
        }
        final String end = TextFixes.terminatorAt(text, lineEnd);
        final String deeper = indentation.contains("\t") ? "\t" : "    ";
        final List<TextEdit> edits = new ArrayList<>();
        edits.add(insert(context, part.start(), HEAD + end + indentation + deeper));
        final Matcher lines = LINE_END.matcher(text).region(part.start(), part.end());
        while (lines.find()) {
            context.cancellation().checkCancelled();
            if (!text.substring(lines.end(), TextFixes.lineEnd(text, lines.end())).isBlank()) {
                edits.add(insert(context, lines.end(), deeper));
            }
        }
        edits.add(insert(context, part.end(), end + indentation + "}"));
        return edits;
    }

    /**
     * Inserts a text.
     *
     * @param context the context of the request
     * @param offset the place
     * @param inserted the text
     * @return the edit
     */
    @NotNull
    private static TextEdit insert(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final String inserted) {
        return TextEdit.replace(Span.of(context.unit().id(), offset, offset), inserted);
    }
}
