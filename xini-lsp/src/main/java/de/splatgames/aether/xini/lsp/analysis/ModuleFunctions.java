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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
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
 * Offers to create a function that a call asks another module of the workspace for.
 *
 * <p>The function is written into the file that stands for the module, its {@code module.xini}, at the end of its last
 * {@code script} block, or into a new block behind its header. A file that runs no scripts cannot take it, so the
 * first file of the module that has {@code #scripts allow} is taken instead, and a module without one gets no offer.
 * A module of the library is never changed.
 *
 * <p>The change stands in another file than the mistake, so it is not proven like the changes of the file itself:
 * the declaration has the types that the call gives and needs, and its value is {@code todo()}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ModuleFunctions {

    /**
     * The code of a name that does not exist.
     */
    private static final String NAME_NOT_FOUND = "XINI2201";

    /**
     * The message about a called name that a module does not declare.
     */
    @NotNull
    private static final Pattern MESSAGE = Pattern.compile("cannot resolve function `([^`]+)` in module `([^`]+)`");

    /**
     * The indentation of one level.
     */
    private static final String INDENT = "    ";

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private ModuleFunctions() {
        throw new AssertionError("no instances");
    }

    /**
     * Offers the functions that the calls of the diagnostics ask other modules for.
     *
     * @param context the context of the request
     * @param proof the load of the request
     * @param diagnostics the diagnostics at the place
     * @param marks whether the messages have a mark behind a backquote inside a name or a value
     * @return one change for each such call whose module can take the function
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final List<FileDiagnostic> diagnostics, final boolean marks) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        final List<CodeAction> actions = new ArrayList<>();
        final Set<String> offered = new HashSet<>();
        MistakeFixes fixes = null;
        for (final FileDiagnostic shown : Objects.requireNonNull(diagnostics, "diagnostics")) {
            context.cancellation().checkCancelled();
            final Diagnostic diagnostic = shown.diagnostic();
            final Matcher message = MESSAGE.matcher(diagnostic.message().toPlainString());
            if (!NAME_NOT_FOUND.equals(String.valueOf(diagnostic.code())) || !message.find()
                    || ModuleName.lookup(message.group(2)) == null
                    || offered.contains(message.group(2) + "::" + message.group(1))) {
                continue;
            }
            final XiniDocument target = target(context, proof,
                    Objects.requireNonNull(ModuleName.lookup(message.group(2))));
            if (target == null || target.unit().resource() == null) {
                continue;
            }
            if (fixes == null) {
                fixes = new MistakeFixes(context, proof, marks);
            }
            final String declared = fixes.exported(diagnostic);
            if (declared == null) {
                continue;
            }
            final ResourceId resource = Objects.requireNonNull(target.unit().resource(), "resource");
            final FileId file = context.analysis().fileId(VfsPath.of(resource.canonical()));
            offered.add(message.group(2) + "::" + message.group(1));
            final Insertion insertion = insertion(target, declared, proof.load(), context);
            actions.add(CodeAction.of("Create function '" + MistakeFixes.shown(message.group(1)) + "' in module '"
                            + MistakeFixes.shown(message.group(2)) + "'", CodeActionKind.QUICK_FIX,
                    WorkspaceEdit.builder().replace(file, insertion.range(), insertion.text()).build())
                    .withSolved(List.of(shown)));
        }
        return actions;
    }

    /**
     * Finds the file of a module that takes a new function.
     *
     * @param context the context of the request
     * @param proof the load of the request
     * @param module the module
     * @return its first file that runs scripts, its {@code module.xini} first; {@code null} for a module of the
     *         library, an unknown one and one whose files run no scripts
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static XiniDocument target(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                       @NotNull final ModuleName module) {
        final XiniEditorLoad load = proof.load();
        if (!load.isLoaded()) {
            return null;
        }
        final List<ResourceId> files = load.evaluator().get(XiniModelQueries.MODULE_TABLE, load.key())
                .filesOf(module);
        if (files.stream().anyMatch(file -> LibraryDocuments.isLibraryName(file.canonical()))) {
            return null;
        }
        for (final ResourceId file : files) {
            context.cancellation().checkCancelled();
            final XiniDocument document = load.graph().find(file);
            if (document != null && load.evaluator().get(XiniModelQueries.HEADER, new FileKey(load.key(), file))
                    .scriptRequest() == ScriptMode.ALLOW) {
                return document;
            }
        }
        return null;
    }

    /**
     * Finds where a declaration goes in a file and how it is written there.
     *
     * <p>A block in a conditional group that is left out does not count, because what it declares does not exist. The
     * text has the line ends of the file.
     *
     * @param document the file
     * @param declared the declaration
     * @param load the load that holds the file
     * @param context the context of the request
     * @return the end of its last active {@code script} block, or a new block behind its header
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Insertion insertion(@NotNull final XiniDocument document, @NotNull final String declared,
                                       @NotNull final XiniEditorLoad load, @NotNull final FeatureContext context) {
        final Insertion insertion = insertion(document, declared, load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(load.key(), Objects.requireNonNull(document.unit().resource(), "resource"))), context);
        return document.text().contains("\r\n")
                ? new Insertion(insertion.range(), insertion.text().replace("\n", "\r\n")) : insertion;
    }

    /**
     * Finds where a declaration goes in a file, written with plain line ends.
     *
     * @param document the file
     * @param declared the declaration
     * @param active the parts of the file that conditional groups keep
     * @param context the context of the request
     * @return the end of its last active {@code script} block, or a new block behind its header
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Insertion insertion(@NotNull final XiniDocument document, @NotNull final String declared,
                                       @NotNull final ActiveItems active, @NotNull final FeatureContext context) {
        final String text = document.text();
        SyntaxNode block = null;
        SyntaxNode header = null;
        int visited = 0;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            if ((visited++ & 0xff) == 0) {
                context.cancellation().checkCancelled();
            }
            if (node.kind().equals(XiniKind.SCRIPT_BLOCK.kind())) {
                if (active.isActive(node.range().start())) {
                    block = node;
                }
            } else if (header == null && node.kind().equals(XiniKind.HEADER.kind())) {
                header = node;
            }
        }
        final SyntaxToken close = block == null ? null : block.lastToken();
        if (close != null && close.kind().equals(XiniKind.R_BRACE.kind())) {
            final int brace = close.range().start();
            int end = brace;
            while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
                end--;
            }
            final String outer = indentation(text, block.range().start());
            return new Insertion(TextRange.of(end, brace), (end > 0 && text.charAt(end - 1) == '{' ? "\n" : "\n\n")
                    + outer + INDENT + declared + "\n" + outer);
        }
        int start = header == null ? 0 : header.range().end();
        if (start > 0 && text.charAt(start - 1) != '\n') {
            final int line = text.indexOf('\n', start);
            start = line < 0 ? text.length() : line + 1;
        }
        final String before = start > 0 && text.charAt(start - 1) != '\n' ? "\n" : "";
        return new Insertion(TextRange.of(start, start), before + "script {\n" + INDENT + declared + "\n}\n");
    }

    /**
     * Returns the indentation of the line of an offset.
     *
     * @param text the text
     * @param offset the offset
     * @return the spaces and tabs at the start of its line
     */
    @NotNull
    private static String indentation(@NotNull final String text, final int offset) {
        final int start = text.lastIndexOf('\n', offset - 1) + 1;
        int end = start;
        while (end < offset && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    /**
     * A text that replaces a range of a file.
     *
     * @param range the range
     * @param text the new text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Insertion(@NotNull TextRange range, @NotNull String text) {
    }
}
