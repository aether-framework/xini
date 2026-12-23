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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.lsp.internal.StrangerMarkdown;
import de.splatgames.aether.xini.model.library.FileDocs;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Adds the documentation comments of a file to its hovers.
 *
 * <p>Only a file whose language version reads documentation comments has any. A documentation that repeats a
 * secret value of the load is replaced by a note, and every text is Markdown in which nothing acts. A hover without
 * documentation keeps its plain text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see SecretTexts
 * @see LibraryMarkdown#documentation
 */
final class DocView {

    /**
     * Largest number of characters of the facts above a documentation that had to be shortened.
     */
    private static final int MAX_HEAD = 2_048;

    /**
     * Largest number of characters of the summary that a long documentation is shortened to.
     */
    private static final int MAX_SUMMARY = 900;

    /**
     * Largest number of characters of the summary of an overriding definition.
     */
    private static final int MAX_OVERRIDE = 200;

    /**
     * Declarations of a configuration file that a doc comment stands above.
     */
    @NotNull
    private static final Set<XiniKind> ENTRIES = EnumSet.of(XiniKind.ENTRY, XiniKind.SECTION,
            XiniKind.UNIT_DECLARATION, XiniKind.UNIT_ENTRY, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM,
            XiniKind.DEFINE_DIRECTIVE);

    /**
     * Declarations of a script that a doc comment stands above.
     */
    @NotNull
    private static final Set<XiniKind> ITEMS = EnumSet.of(XiniKind.FN_DECL, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL,
            XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL);

    /**
     * All declarations that a doc comment stands above.
     */
    @NotNull
    private static final Set<XiniKind> DECLARATIONS = EnumSet.copyOf(ENTRIES);

    static {
        DECLARATIONS.addAll(ITEMS);
    }

    /**
     * The load of the request.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * Creates a view of the documentation of a load.
     *
     * @param load the load of the request
     * @throws NullPointerException if {@code load} is {@code null}
     */
    DocView(@NotNull final NavigationLoad load) {
        this.load = Objects.requireNonNull(load, "load");
    }

    /**
     * Builds the hover of a key.
     *
     * <p>The documentation of the lowest definition that has one stands first, as it explains the key for every file
     * above it. Each documentation of a higher definition follows with its summary, the first paragraph.
     *
     * @param text the plain hover
     * @param declaration the definition under the caret
     * @param secret whether the key is secret by the rules of the model
     * @param deprecated the message of {@code deprecated}, or {@code null} if the key is not deprecated
     * @return the hover, in plain text without documentation
     */
    @NotNull
    Markup key(@NotNull final String text, @NotNull final Declaration declaration, final boolean secret,
               @Nullable final String deprecated) {
        final List<Declaration> chain = new ArrayList<>(this.load.lower(declaration).reversed());
        chain.add(declaration);
        final boolean hidden = secret || chain.stream().anyMatch(Declaration::isSecret);
        LibraryDoc first = null;
        final List<String> more = new ArrayList<>();
        for (final Declaration definition : chain) {
            final LibraryDoc doc = this.entry(definition.resource(), definition.keySpan(), hidden);
            if (doc == null) {
                continue;
            }
            if (first == null) {
                first = doc;
                if (deprecated != null && !this.hides(deprecated, hidden)) {
                    more.add(("**Deprecated** " + StrangerMarkdown.line(deprecated)).strip());
                }
            } else if (more.size() <= HoverText.MAX_OVERRIDES) {
                more.add("Override in " + LibraryMarkdown.code(HoverText.shown(definition.resource())) + ": "
                        + summary(doc, MAX_OVERRIDE));
            }
        }
        return markup(text, first, more);
    }

    /**
     * Builds the hover of any other declaration of a configuration file.
     *
     * @param text the plain hover, or {@code null}
     * @param file the file of the declaration
     * @param name the span of its name
     * @param secret whether short secret values count: the declaration is secret or encloses what is
     * @return the hover, in plain text without documentation, or {@code null} without a plain hover
     */
    @Nullable
    Markup declaration(@Nullable final String text, @NotNull final ResourceId file, @NotNull final Span name,
                       final boolean secret) {
        return text == null ? null : markup(text, this.entry(file, name, secret), List.of());
    }

    /**
     * Builds the hover of a declaration in a script.
     *
     * @param text the plain hover, or {@code null}
     * @param file the file of the script
     * @param name the span of the declared name, or {@code null} if it was not found
     * @return the hover, in plain text without documentation, or {@code null} without a plain hover
     */
    @Nullable
    Markup item(@Nullable final String text, @NotNull final ResourceId file, @Nullable final Span name) {
        if (text == null) {
            return null;
        }
        final SyntaxTree tree = name == null || this.document(file) == null ? null
                : this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                        new FileKey(this.load.load().key(), file)).tree();
        return markup(text, tree == null ? null : this.read(tree, name, ITEMS, false), List.of());
    }

    /**
     * Builds the hover of a module.
     *
     * @param text the plain hover
     * @param file the file of the module, or {@code null} if none is loaded
     * @return the hover, in plain text if the file has no documentation of its own
     */
    @NotNull
    Markup module(@NotNull final String text, @Nullable final ResourceId file) {
        final XiniDocument document = file == null ? null : this.document(file);
        final LibraryDoc doc = document == null ? null : FileDocs.file(document.syntax());
        return markup(text, doc == null ? null : this.mask(doc, true), List.of());
    }

    /**
     * Reads the documentation of a declaration of a configuration file.
     *
     * @param file the file
     * @param name the span of the declared name
     * @param secret whether short secret values count: the declaration is secret or encloses what is
     * @return the documentation without secret values, or {@code null} for none
     */
    @Nullable
    private LibraryDoc entry(@NotNull final ResourceId file, @NotNull final Span name, final boolean secret) {
        final XiniDocument document = this.document(file);
        return document == null || !name.unit().equals(document.unit().id()) ? null
                : this.read(document.syntax(), name, ENTRIES, secret);
    }

    /**
     * Reads the documentation of the declaration around a name.
     *
     * @param tree the tree that holds the declaration
     * @param name the span of the name
     * @param kinds kinds of the declaration
     * @param secret whether short secret values count: the declaration is secret or encloses what is
     * @return the documentation without secret values, or {@code null} for none
     */
    @Nullable
    private LibraryDoc read(@NotNull final SyntaxTree tree, @NotNull final Span name,
                            @NotNull final Set<XiniKind> kinds, final boolean secret) {
        final LibraryDoc doc = written(tree, name, kinds);
        return doc == null ? null : this.mask(doc, secret);
    }

    /**
     * Reads the documentation of the declaration around a name as it is written.
     *
     * @param tree the tree that holds the declaration
     * @param name the span of the name
     * @param kinds kinds of the declaration
     * @return the documentation, or {@code null} for none
     */
    @Nullable
    private static LibraryDoc written(@NotNull final SyntaxTree tree, @NotNull final Span name,
                                      @NotNull final Set<XiniKind> kinds) {
        if (name.end() > tree.root().fullRange().end()) {
            return null;
        }
        final SyntaxToken token = tree.root().tokenAtOffset(name.start()).right();
        SyntaxNode node = token == null ? null : token.parent();
        while (node != null && !kinds.contains(XiniKind.of(node.kind()))) {
            node = node.parent();
        }
        return node == null ? null : FileDocs.of(node);
    }

    /**
     * Reads the documentation of a declaration of a file or of its scripts as it is written.
     *
     * @param load the load that read the file
     * @param file the file
     * @param name the span of the declared name
     * @return the documentation, or {@code null} for none or when the version of the file reads no documentation
     */
    @Nullable
    static LibraryDoc written(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                              @NotNull final Span name) {
        final XiniDocument document = load.graph().find(file);
        final SyntaxTree tree = document == null || !document.options().docComments() ? null
                : load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, new FileKey(load.key(), file)).tree();
        return tree == null ? null : written(tree, name, DECLARATIONS);
    }

    /**
     * Returns a file if its version reads documentation comments.
     *
     * @param file the file
     * @return the parsed file, or {@code null}
     */
    @Nullable
    private XiniDocument document(@NotNull final ResourceId file) {
        final XiniDocument document = this.load.load().graph().find(file);
        return document != null && document.options().docComments() ? document : null;
    }

    /**
     * Replaces a documentation that repeats a secret value.
     *
     * @param doc the documentation as written
     * @param near whether it documents a secret key or something that encloses one
     * @return the documentation to show, a note instead of one that repeats a value, or {@code null} if not every
     *         secret value is known
     */
    @Nullable
    private LibraryDoc mask(@NotNull final LibraryDoc doc, final boolean near) {
        final SecretTexts secrets = this.load.secretTexts();
        if (!secrets.isComplete()) {
            return null;
        }
        return secrets.repeats(doc, near, this.load.cancellation())
                ? new LibraryDoc(SecretTexts.NOTE, SecretTexts.NOTE, null, new LinkedHashMap<>(), null,
                        new LinkedHashMap<>(), List.of(), null, List.of(), List.of()) : doc;
    }

    /**
     * Reports whether a text repeats a secret value, or cannot be checked.
     *
     * @param text the text as written
     * @param near whether it belongs to a secret key
     * @return whether it must not be shown
     */
    private boolean hides(@NotNull final String text, final boolean near) {
        final SecretTexts secrets = this.load.secretTexts();
        return !secrets.isComplete() || secrets.repeats(text, near, this.load.cancellation());
    }

    /**
     * Joins the facts of a declaration and its documentation.
     *
     * @param text the plain hover
     * @param doc the documentation, or {@code null}
     * @param more blocks behind the documentation
     * @return Markdown, or the plain text without documentation
     */
    @NotNull
    private static Markup markup(@NotNull final String text, @Nullable final LibraryDoc doc,
                                 @NotNull final List<String> more) {
        final String shown = doc == null ? "" : LibraryMarkdown.documentation(doc);
        if (doc == null || shown.isEmpty() && more.isEmpty()) {
            return Markup.plaintext(text);
        }
        final StringBuilder full = new StringBuilder(LibraryMarkdown.facts(text));
        if (!shown.isEmpty()) {
            full.append("\n\n").append(shown);
        }
        for (final String block : more) {
            full.append("\n\n").append(block);
        }
        if (full.length() <= HoverText.MAX_HOVER) {
            return Markup.markdown(full.toString());
        }
        int limit = MAX_HEAD;
        String head = LibraryMarkdown.facts(cut(text, limit));
        // A text of backticks needs a fence as long as itself, so it is cut until room for the summary is left.
        while (head.length() > HoverText.MAX_HOVER * 3 / 4) {
            limit /= 2;
            head = LibraryMarkdown.facts(cut(text, limit));
        }
        limit = MAX_SUMMARY;
        String sentence = summary(doc, limit);
        while (head.length() + sentence.length() + 2 > HoverText.MAX_HOVER) {
            limit /= 2;
            sentence = summary(doc, limit);
        }
        return Markup.markdown(sentence.isEmpty() ? head : head + "\n\n" + sentence);
    }

    /**
     * Renders the summary of a documentation.
     *
     * @param doc the documentation
     * @param limit largest number of its characters
     * @return Markdown without a line end
     */
    @NotNull
    private static String summary(@NotNull final LibraryDoc doc, final int limit) {
        return StrangerMarkdown.line(cut(doc.summary(), limit));
    }

    /**
     * Shortens a text.
     *
     * @param text the text
     * @param limit largest number of characters in front of the ellipsis
     * @return the text, with an ellipsis if something was cut
     */
    @NotNull
    private static String cut(@NotNull final String text, final int limit) {
        if (text.length() <= limit) {
            return text;
        }
        final int end = limit > 0 && Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end) + "...";
    }
}
