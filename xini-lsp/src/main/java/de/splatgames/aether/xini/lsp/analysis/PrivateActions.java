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
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offers to write {@code pub} in front of an item or a quantity type that another module may not name.
 *
 * <p>It is the change Java offers for a private method of another class: the declaration is opened up where it stands,
 * which is mostly another file than the one with the error. A declaration in a file of the library, or in a file that
 * is not on the disk, is never changed, and nothing is offered while the document of the request is itself a file of
 * the library. A name that is out of reach because its module runs no scripts has no such change.
 *
 * <h2>Thread safety</h2>
 * Stateless; each call serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PrivateActions {

    /**
     * Code of the error about a private item of a script.
     */
    @NotNull
    private static final String PRIVATE_ITEM = "XINI2204";

    /**
     * Code of the error about a quantity type without {@code pub}.
     */
    @NotNull
    private static final String PRIVATE_QUANTITY = "XINI1132";

    /**
     * The word in front of the name of an item of a script.
     */
    @NotNull
    private static final Pattern ITEM_WORD = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:fn|struct|enum|const|type)"
            + "(?![\\p{L}\\p{N}_])");

    /**
     * The word in front of the name of a quantity type.
     */
    @NotNull
    private static final Pattern UNIT_WORD = Pattern.compile("(?<![\\p{L}\\p{N}_-])unit(?![\\p{L}\\p{N}_-])");

    /**
     * Largest number of changes that one request offers.
     */
    private static final int MAX_ACTIONS = 8;

    /**
     * Largest number of nodes above the name that are asked for its place.
     */
    private static final int MAX_DEPTH = 8;

    /**
     * Not instantiable.
     */
    private PrivateActions() {
    }

    /**
     * Offers the changes for the private names among the diagnostics of a place.
     *
     * @param context the context of the request
     * @param proof the checks of the request, whose load reads the declaring files
     * @param diagnostics the diagnostics at the place
     * @return the changes, one for each declaration
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(proof, "proof");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final XiniEditorLoad load = proof.load();
        if (!load.isLoaded() || LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        final List<CodeAction> actions = new ArrayList<>();
        final Set<String> offered = new LinkedHashSet<>();
        for (final FileDiagnostic diagnostic : diagnostics) {
            context.cancellation().checkCancelled();
            if (actions.size() >= MAX_ACTIONS) {
                break;
            }
            final Opening opening = opening(context, load, diagnostic.diagnostic());
            if (opening == null) {
                continue;
            }
            final FileRange place = load.locate(opening.at());
            if (place == null || !isEditable(context.analysis().path(place.file()))
                    || !offered.add(place.file() + "@" + place.range().start())) {
                continue;
            }
            final WorkspaceEdit edit = WorkspaceEdit.builder()
                    .replace(place.file(), TextRange.of(place.range().start(), place.range().start()), "pub ")
                    .build();
            actions.add(CodeAction.of(title(opening.name()), CodeActionKind.QUICK_FIX, edit)
                    .withSolved(List.of(diagnostic)));
        }
        return actions;
    }

    /**
     * Returns the title of the change for a name.
     *
     * @param name the name of the item or the quantity type
     * @return the title, in the words of Java's change
     */
    @NotNull
    static String title(@NotNull final String name) {
        return "Make '" + name + "' pub";
    }

    /**
     * Reports whether a declaring file may be changed.
     *
     * @param path the path of the file
     * @return whether it is a file on the disk and no file of the library
     * @throws NullPointerException if {@code path} is {@code null}
     */
    static boolean isEditable(@NotNull final VfsPath path) {
        return !LibraryDocuments.isLibrary(Objects.requireNonNull(path, "path"))
                && path.value().startsWith("file:");
    }

    /**
     * Finds where {@code pub} goes for a diagnostic.
     *
     * <p>An item of a script is looked for in the namespace that its place needs, and a type place also finds a
     * quantity type. A host function is never looked for: it cannot be {@code pub}.
     *
     * @param context the context of the request
     * @param load the load of the request
     * @param diagnostic a diagnostic of the document
     * @return the place and the name, or {@code null} when the diagnostic is about no private declaration that a
     *         {@code pub} opens
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static Opening opening(@NotNull final FeatureContext context, @NotNull final XiniEditorLoad load,
                                   @NotNull final Diagnostic diagnostic) {
        final String code = String.valueOf(diagnostic.code());
        final boolean item = code.equals(PRIVATE_ITEM);
        if (!item && !code.equals(PRIVATE_QUANTITY)
                || !(diagnostic.message() instanceof final Message.Formatted formatted)) {
            return null;
        }
        // a module that runs no scripts stays out of reach with pub; only that case has a note
        if (diagnostic.notes().stream().anyMatch(note -> note.kind() == NoteKind.NOTE)) {
            return null;
        }
        final String name = argument(formatted, "name");
        final String module = argument(formatted, "module");
        final ModuleName named = module == null ? null : ModuleName.lookup(module);
        if (name == null || named == null) {
            return null;
        }
        final List<XiniNamespace> namespaces = item ? namespaces(context, load, diagnostic) : List.of();
        final List<ResourceId> files = moduleFiles(load, named);
        for (final ResourceId file : files) {
            load.cancellation().checkCancelled();
            final XiniDocument document = load.graph().find(file);
            final Span at = document == null || namespaces.isEmpty() ? null
                    : itemWord(load, file, document.text(), name, namespaces);
            if (at != null) {
                return new Opening(name, at);
            }
        }
        if (item && !namespaces.contains(XiniNamespace.TYPE)) {
            return null;
        }
        for (final ResourceId file : files) {
            load.cancellation().checkCancelled();
            final XiniDocument document = load.graph().find(file);
            final Span at = document == null ? null : unitWord(load, file, document.text(), name);
            if (at != null) {
                return new Opening(name, at);
            }
        }
        return null;
    }

    /**
     * Returns the namespaces that the name of a diagnostic needs at its place.
     *
     * <p>A type annotation, the owner of a variant and the name of a struct literal or a struct pattern need a type, a
     * {@code use} item takes both, every other path needs a value. The checker refuses the path, so its place comes
     * from the syntax, as in {@code de.splatgames.aether.xini.lsp.navigation.ScriptSites}, which chooses the same way.
     *
     * @param context the context of the request
     * @param load the load of the request
     * @param diagnostic the diagnostic
     * @return the namespaces, the likelier one first
     */
    @NotNull
    private static List<XiniNamespace> namespaces(@NotNull final FeatureContext context,
                                                  @NotNull final XiniEditorLoad load,
                                                  @NotNull final Diagnostic diagnostic) {
        final List<XiniNamespace> both = List.of(XiniNamespace.VALUE, XiniNamespace.TYPE);
        final Span span = diagnostic.anchorSpan();
        final XiniDocument own = load.own();
        if (span == null || own == null || !span.unit().equals(context.unit().id())) {
            return both;
        }
        final SyntaxTree scripts = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, load.rootFile()).tree();
        final SyntaxNode root = (scripts == null ? own.syntax() : scripts).root();
        final SyntaxToken token = root.tokenAtOffset(span.start()).preferRight();
        SyntaxNode node = token == null ? null : token.parent();
        for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
            final SyntaxKind kind = node.kind();
            if (kind.equals(XiniKind.TYPE_REFERENCE.kind())) {
                return List.of(XiniNamespace.TYPE);
            }
            if (kind.equals(XiniKind.USE_DECL.kind())) {
                return both;
            }
            final int names = kind.equals(XiniKind.NAME_EXPR.kind()) ? new NameExprView(node).names().size()
                    : kind.equals(XiniKind.NAME_PATTERN.kind()) ? new NamePatternView(node).names().size() : -1;
            if (names >= 0) {
                final SyntaxNode parent = node.parent();
                final boolean struct = parent != null && node.equals(parent.firstChild())
                        && (parent.kind().equals(XiniKind.STRUCT_EXPR.kind())
                        || parent.kind().equals(XiniKind.STRUCT_PATTERN.kind()));
                return List.of(names > 1 || struct ? XiniNamespace.TYPE : XiniNamespace.VALUE);
            }
            node = node.parent();
        }
        return both;
    }

    /**
     * Returns the value of an argument of a message.
     *
     * @param message the message
     * @param name the name of the argument
     * @return its value, or {@code null} when the message has no such argument
     */
    @Nullable
    private static String argument(@NotNull final Message.Formatted message, @NotNull final String name) {
        for (final Arg argument : message.args()) {
            if (argument.name().equals(name)) {
                return argument.value();
            }
        }
        return null;
    }

    /**
     * Returns the files of a module that the load reads.
     *
     * @param load the load of the request
     * @param module the module
     * @return its files, in the order of the module table
     */
    @NotNull
    private static List<ResourceId> moduleFiles(@NotNull final XiniEditorLoad load, @NotNull final ModuleName module) {
        final List<ResourceId> files = new ArrayList<>();
        for (final ResourceId file : load.evaluator().get(XiniModelQueries.MODULE_TABLE, load.key())
                .filesOf(module)) {
            if (load.graph().find(file) != null) {
                files.add(file);
            }
        }
        return files;
    }

    /**
     * Finds the word of a private item of a file.
     *
     * @param load the load of the request
     * @param file the file
     * @param text the text of the file
     * @param name the name of the item
     * @param namespaces the namespaces to look in, in their order
     * @return an empty span at the word that starts the declaration, or {@code null} when the file declares no such
     *         private item
     */
    @Nullable
    private static Span itemWord(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                 @NotNull final String text, @NotNull final String name,
                                 @NotNull final List<XiniNamespace> namespaces) {
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(load.key(), file));
        for (final XiniNamespace namespace : namespaces) {
            final ScriptItems.Declaration declaration = items.find(name, namespace);
            if (declaration != null && !declaration.isPublic()) {
                return word(ITEM_WORD, text, declaration.span(), declaration.nameSpan());
            }
        }
        return null;
    }

    /**
     * Finds the word of a private quantity type of a file.
     *
     * @param load the load of the request
     * @param file the file
     * @param text the text of the file
     * @param name the name of the type
     * @return an empty span at {@code unit}, or {@code null} when the file declares no such private type
     */
    @Nullable
    private static Span unitWord(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                 @NotNull final String text, @NotNull final String name) {
        final QuantityDeclaration declaration = load.evaluator()
                .get(XiniModelQueries.QUANTITY_TYPES, new FileKey(load.key(), file)).find(name);
        return declaration == null || declaration.isPublic() ? null
                : word(UNIT_WORD, text, declaration.span(), declaration.nameSpan());
    }

    /**
     * Finds the last word of a kind between the start of a declaration and its name.
     *
     * @param word the word
     * @param text the text of the file
     * @param declaration the span of the declaration
     * @param name the span of its name
     * @return an empty span at the word, or {@code null} when it is not there
     */
    @Nullable
    private static Span word(@NotNull final Pattern word, @NotNull final String text, @NotNull final Span declaration,
                             @NotNull final Span name) {
        final int start = Math.max(0, Math.min(declaration.start(), name.start()));
        if (name.start() > text.length()) {
            return null;
        }
        final Matcher found = word.matcher(text).region(start, name.start());
        int at = -1;
        while (found.find()) {
            at = found.start();
        }
        return at < 0 ? null : new Span(name.unit(), at, at);
    }

    /**
     * Where {@code pub} goes, and the name it opens.
     *
     * @param name the name of the item or the quantity type
     * @param at an empty span in the declaring file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Opening(@NotNull String name, @NotNull Span at) {
    }
}
