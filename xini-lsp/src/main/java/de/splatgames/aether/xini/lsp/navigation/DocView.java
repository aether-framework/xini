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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.DocLinks;
import de.splatgames.aether.xini.lsp.internal.DocPage;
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
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Adds the documentation comments of a file to its pages.
 *
 * <p>Only a file whose language version reads documentation comments has any. Every text is Markdown in which nothing
 * acts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryMarkdown#documented
 */
final class DocView {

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
     * Adds the documentation of a key.
     *
     * <p>The documentation of the lowest definition that has one stands first, as it explains the key for every file
     * above it. Each documentation of a higher definition follows with its summary, the first paragraph.
     *
     * @param page the page of the key
     * @param declaration the definition under the caret
     * @param deprecated the message of {@code deprecated}, or {@code null} if the key is not deprecated
     * @return the page with the documentation
     */
    @NotNull
    DocPage key(@NotNull final DocPage page, @NotNull final Declaration declaration,
                @Nullable final String deprecated) {
        final List<Declaration> chain = new ArrayList<>(this.load.lower(declaration).reversed());
        chain.add(declaration);
        DocPage result = deprecated == null ? page : page.withDeprecated(
                StrangerMarkdown.line(deprecated, DocLinks.NONE));
        boolean first = true;
        int more = 0;
        for (final Declaration definition : chain) {
            final LibraryDoc doc = this.entry(definition.resource(), definition.keySpan());
            if (doc == null) {
                continue;
            }
            if (first) {
                result = LibraryMarkdown.documented(result, doc,
                        DocReferences.links(this.load, definition.resource(), definition.keySpan()));
                first = false;
            } else if (more++ < HoverText.MAX_OVERRIDES) {
                result = result.withText(result.text() + "\n\nOverride in "
                        + LibraryMarkdown.code(HoverText.shown(definition.resource())) + ": "
                        + StrangerMarkdown.line(DocPage.cut(doc.summary(), MAX_OVERRIDE),
                                DocReferences.links(this.load, definition.resource(), definition.keySpan())),
                        result.summary());
            }
        }
        return result;
    }

    /**
     * Adds the documentation of any other declaration of a configuration file.
     *
     * @param page the page, or {@code null}
     * @param file the file of the declaration
     * @param name the span of its name
     * @return the page with the documentation, or {@code null} without a page
     */
    @Nullable
    DocPage declaration(@Nullable final DocPage page, @NotNull final ResourceId file, @NotNull final Span name) {
        return page == null ? null : this.documented(page, this.entry(file, name), file, name);
    }

    /**
     * Adds the documentation of a declaration in a script.
     *
     * @param page the page, or {@code null}
     * @param file the file of the script
     * @param name the span of the declared name, or {@code null} if it was not found
     * @return the page with the documentation, or {@code null} without a page
     */
    @Nullable
    DocPage item(@Nullable final DocPage page, @NotNull final ResourceId file, @Nullable final Span name) {
        if (page == null) {
            return null;
        }
        final SyntaxTree tree = name == null || this.document(file) == null ? null
                : this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                        new FileKey(this.load.load().key(), file)).tree();
        return this.documented(page, tree == null ? null : read(tree, name, ITEMS), file, name);
    }

    /**
     * Adds the documentation of a file to the page of its module.
     *
     * @param page the page
     * @param file the file of the module, or {@code null} if none is loaded
     * @return the page with the documentation
     */
    @NotNull
    DocPage module(@NotNull final DocPage page, @Nullable final ResourceId file) {
        final XiniDocument document = file == null ? null : this.document(file);
        return document == null ? page : this.documented(page, FileDocs.file(document.syntax()), file, null);
    }

    /**
     * Adds a documentation to a page.
     *
     * @param page the page
     * @param doc the documentation, or {@code null}
     * @param file the file that holds the documentation
     * @param name the span of the documented name, or {@code null} for the documentation of the file
     * @return the page, with the documentation if there is one
     */
    @NotNull
    private DocPage documented(@NotNull final DocPage page, @Nullable final LibraryDoc doc,
                               @NotNull final ResourceId file, @Nullable final Span name) {
        return doc == null ? page
                : LibraryMarkdown.documented(page, doc, DocReferences.links(this.load, file, name));
    }

    /**
     * Reads the documentation of a declaration of a configuration file.
     *
     * @param file the file
     * @param name the span of the declared name
     * @return the documentation, or {@code null} for none
     */
    @Nullable
    private LibraryDoc entry(@NotNull final ResourceId file, @NotNull final Span name) {
        final XiniDocument document = this.document(file);
        return document == null || !name.unit().equals(document.unit().id()) ? null
                : read(document.syntax(), name, ENTRIES);
    }

    /**
     * Reads the documentation of the declaration around a name.
     *
     * @param tree the tree that holds the declaration
     * @param name the span of the name
     * @param kinds kinds of the declaration
     * @return the documentation, or {@code null} for none
     */
    @Nullable
    private static LibraryDoc read(@NotNull final SyntaxTree tree, @NotNull final Span name,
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
        return tree == null ? null : read(tree, name, DECLARATIONS);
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
}
