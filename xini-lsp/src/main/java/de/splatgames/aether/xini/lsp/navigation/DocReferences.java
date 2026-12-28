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

import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.lsp.internal.DocLinks;
import de.splatgames.aether.xini.lsp.internal.StrangerMarkdown;
import de.splatgames.aether.xini.model.library.FileDocs;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds what the names in the documentation comments of a file refer to.
 *
 * <p>A name means what it means at the documented declaration: first a parameter of the documented function or a
 * member of the type around the comment, then what a script of the file finds under the name, then a key or a section.
 * A key or a section stands beside the documented declaration, or below the root of the configuration. {@code ::}
 * leads from a type to a member and from a module to an item, and {@code self}, {@code super} and {@code root} begin a
 * path as in a script.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DocReferences {

    /**
     * Greatest number of names that are read in one file.
     */
    private static final int MAX_MENTIONS = 100_000;

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Greatest number of characters of a name that is looked up. The text of a {@code @see} can be of any length, and
     * each {@code ::} of a name is one level of the lookup.
     */
    private static final int MAX_NAME = 1_024;

    /**
     * Number of characters of a documentation mark.
     */
    private static final int MARK_LENGTH = 3;

    /**
     * What a documentation comment stands above.
     */
    @NotNull
    private static final Set<XiniKind> DOCUMENTED = EnumSet.of(XiniKind.ENTRY, XiniKind.SECTION,
            XiniKind.UNIT_DECLARATION, XiniKind.UNIT_ENTRY, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM,
            XiniKind.DEFINE_DIRECTIVE, XiniKind.FN_DECL, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL,
            XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.EXTERN_FN_DECL,
            XiniKind.EXTERN_CAPABILITY_DECL, XiniKind.FIELD_DECL, XiniKind.VARIANT);

    /**
     * The load of the request.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * The file with the comments.
     */
    @NotNull
    private final ResourceId file;

    /**
     * The parsed file.
     */
    @NotNull
    private final XiniDocument document;

    /**
     * The syntax of the file, with that of its scripts when they were read.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Offsets of the {@code //!} lines that document the file. Such a line further down refers to nothing.
     */
    @NotNull
    private final Set<Integer> fileLines;

    /**
     * The names of the scripts of the load.
     */
    @NotNull
    private final ScriptScopes scopes;

    /**
     * The declarations of the library.
     */
    @NotNull
    private final LibraryNames library;

    /**
     * The paths of the sections by the start of their header.
     */
    @NotNull
    private final Map<Integer, XiniPath> headers;

    /**
     * What a path names, for every path that was asked for.
     */
    @NotNull
    private final Map<XiniPath, ConfigurationTarget> paths = new HashMap<>();

    /**
     * The paths that name nothing.
     */
    @NotNull
    private final Set<XiniPath> unknown = new HashSet<>();

    /**
     * Prepares the names of a file.
     *
     * @param load the load of the request
     * @param file the file with the comments
     * @param document the parsed file
     */
    private DocReferences(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                          @NotNull final XiniDocument document) {
        final FileKey key = new FileKey(load.load().key(), file);
        this.load = load;
        this.file = file;
        this.document = document;
        final SyntaxTree scripts = load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
        this.tree = scripts == null ? document.syntax() : scripts;
        this.fileLines = FileDocs.fileLines(document.syntax());
        this.scopes = load.load().evaluator().get(XiniScriptQueries.SCOPES, load.load().key());
        this.library = new ShippedLibrary(file, "");
        this.headers = XiniPaths.headers(load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES, key));
    }

    /**
     * Opens the comments of a file.
     *
     * @param load the load of the request
     * @param file the file
     * @return the comments, or {@code null} when the load did not read the file or its version has none
     */
    @Nullable
    private static DocReferences open(@NotNull final NavigationLoad load, @NotNull final ResourceId file) {
        final XiniDocument document = load.load().graph().find(file);
        return document == null || !document.options().docComments() ? null
                : new DocReferences(load, file, document);
    }

    /**
     * Reads the names in the comments of a file.
     *
     * @param load the load of the request
     * @param file the file
     * @return the names in written order, those that name nothing included
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Mention> of(@NotNull final NavigationLoad load, @NotNull final ResourceId file) {
        final DocReferences references = open(load, file);
        return references == null ? List.of() : references.read(-1);
    }

    /**
     * Finds what the name at an offset refers to, reading only the comment that holds it.
     *
     * @param load the load of the request
     * @param file the file
     * @param offset UTF-16 offset in the file
     * @return the site, or {@code null} when no comment names something there
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Site at(@NotNull final NavigationLoad load, @NotNull final ResourceId file, final int offset) {
        final XiniDocument document = load.load().graph().find(file);
        if (document == null || !document.options().docComments() || !inComment(document, offset)) {
            return null;
        }
        Site touching = null;
        for (final Mention mention : new DocReferences(load, file, document).read(offset)) {
            for (final Site site : mention.sites()) {
                final Span name = site.nameSpan();
                if (offset >= name.start() && offset < name.end()) {
                    return site;
                }
                if (offset == name.end()) {
                    touching = site;
                }
            }
        }
        return touching;
    }

    /**
     * Reports whether a line begins with the mark of a documentation comment.
     *
     * @param document the parsed file
     * @param offset an offset in the line
     * @return whether it does
     */
    private static boolean inComment(@NotNull final XiniDocument document, final int offset) {
        final String text = document.text().toString();
        if (offset > text.length()) {
            return false;
        }
        int start = offset;
        while (start > 0 && text.charAt(start - 1) != '\n' && text.charAt(start - 1) != '\r') {
            start--;
        }
        while (start < text.length() && (text.charAt(start) == ' ' || text.charAt(start) == '\t')) {
            start++;
        }
        return text.startsWith("///", start) || text.startsWith("//!", start);
    }

    /**
     * Finds what the documentation of a declaration refers to.
     *
     * @param load the load of the request
     * @param file the file with the documentation
     * @param name the span of the declared name, or {@code null} for the documentation of the file
     * @return the links of the page
     */
    @NotNull
    static DocLinks links(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                          @Nullable final Span name) {
        final DocReferences references = open(load, file);
        if (references == null) {
            return DocLinks.NONE;
        }
        final Near near = references.near(name == null ? null : references.declaration(name));
        return written -> {
            final List<Site> sites = references.resolve(near, path(written), 0,
                    StrangerMarkdown.Mention.Form.BRACKETS);
            if (sites.isEmpty()) {
                return null;
            }
            final List<NavigationTarget> targets =
                    XiniDefinition.targets(load.context(), load, sites.getLast());
            return targets.isEmpty() ? null
                    : DeclarationLinks.address(load.context(), targets.getFirst().focus());
        };
    }

    /**
     * Takes the arguments and parentheses from a name, as in {@code take()}.
     *
     * @param written the name as written
     * @return the part that names the declaration
     */
    @NotNull
    private static String path(@NotNull final String written) {
        int end = 0;
        while (end < written.length() && "<(".indexOf(written.charAt(end)) < 0) {
            end++;
        }
        return written.substring(0, end);
    }

    /**
     * Reads the comments of the file.
     *
     * @param offset an offset in the only comment to read, or {@code -1} for all
     * @return the names in written order
     */
    @NotNull
    private @Unmodifiable List<Mention> read(final int offset) {
        final List<Mention> found = new ArrayList<>();
        int steps = 0;
        for (final SyntaxToken token : this.tree.root().descendantTokens()) {
            if (++steps % POLL_INTERVAL == 0) {
                this.load.cancellation().checkCancelled();
            }
            if (found.size() >= MAX_MENTIONS || offset >= 0 && token.fullRange().start() > offset) {
                break;
            }
            if (offset < 0 || token.range().start() >= offset) {
                this.comments(token, found);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Reads the comments in front of a token: those of the declaration that begins with it, and those of the file.
     *
     * @param token the token
     * @param found receives the names
     */
    private void comments(@NotNull final SyntaxToken token, @NotNull final List<Mention> found) {
        final Comment inner = new Comment();
        final Comment outer = new Comment();
        boolean emptyLine = true;
        int offset = token.fullRange().start();
        for (final SyntaxTrivia trivia : token.leadingTrivia()) {
            final XiniKind kind = XiniKind.of(trivia.kind());
            if (kind == XiniKind.NEWLINE) {
                if (emptyLine) {
                    outer.clear();
                }
                emptyLine = true;
            } else if (kind != XiniKind.WHITESPACE) {
                emptyLine = false;
                if (kind == XiniKind.DOC_LINE || kind == XiniKind.DOC_COMMENT) {
                    outer.add(trivia.text(), offset);
                } else if (kind == XiniKind.INNER_DOC_LINE && this.fileLines.contains(offset)) {
                    inner.add(trivia.text(), offset);
                }
            }
            offset += trivia.text().length();
        }
        if (!inner.isEmpty()) {
            this.names(inner, this.near(null), found);
        }
        final SyntaxNode declaration = outer.isEmpty() ? null : documented(token);
        if (declaration != null) {
            this.names(outer, this.near(declaration), found);
        }
    }

    /**
     * Reads the names of one comment.
     *
     * @param comment the comment
     * @param near what is near the documented declaration
     * @param found receives the names
     */
    private void names(@NotNull final Comment comment, @NotNull final Near near,
                       @NotNull final List<Mention> found) {
        this.load.cancellation().checkCancelled();
        final String text = comment.text.toString();
        int line = 0;
        for (final StrangerMarkdown.Mention mention : StrangerMarkdown.mentions(text)) {
            if (found.size() >= MAX_MENTIONS) {
                return;
            }
            final TextRange range = mention.range();
            while (line + 1 < comment.lines.size() && comment.lines.get(line + 1) <= range.start()) {
                line++;
            }
            final int start = comment.offsets.get(line) + range.start() - comment.lines.get(line);
            final String name = path(text.substring(range.start(), range.end()));
            found.add(new Mention(this.span(start, start + name.length()), name, mention.form(),
                    this.resolve(near, name, start, mention.form())));
        }
    }

    /**
     * Finds the declaration that begins with a token.
     *
     * @param token the token behind the comment
     * @return the declaration, or {@code null}
     */
    @Nullable
    private static SyntaxNode documented(@NotNull final SyntaxToken token) {
        SyntaxNode node = token.parent();
        while (node != null && node.fullRange().start() == token.fullRange().start()) {
            if (DOCUMENTED.contains(XiniKind.of(node.kind()))) {
                return node;
            }
            node = node.parent();
        }
        return null;
    }

    /**
     * Finds the declaration around its name.
     *
     * @param name the span of the name
     * @return the declaration, or {@code null}
     */
    @Nullable
    private SyntaxNode declaration(@NotNull final Span name) {
        if (name.end() > this.tree.root().fullRange().end()) {
            return null;
        }
        final SyntaxToken token = this.tree.root().tokenAtOffset(name.start()).right();
        SyntaxNode node = token == null ? null : token.parent();
        while (node != null && !DOCUMENTED.contains(XiniKind.of(node.kind()))) {
            node = node.parent();
        }
        return node;
    }

    /**
     * Collects what is near a documented declaration.
     *
     * @param declaration the declaration, or {@code null} for the file
     * @return its section, the type around it and its parameters
     */
    @NotNull
    private Near near(@Nullable final SyntaxNode declaration) {
        if (declaration == null) {
            return new Near(XiniPath.root(), null, List.of());
        }
        XiniPath section = null;
        SyntaxToken type = null;
        SyntaxNode node = declaration;
        while (node != null && section == null) {
            switch (XiniKind.of(node.kind())) {
                case SECTION -> {
                    final SyntaxNode header = node.child(XiniKind.SECTION_HEADER.kind());
                    section = header == null ? null : this.headers.get(header.span().start());
                }
                case STRUCT_DECL -> type = new StructDeclView(node).nameToken();
                case ENUM_DECL -> type = new EnumDeclView(node).nameToken();
                case IMPL_DECL -> type = new ImplDeclView(node).typeNameToken();
                case null, default -> {
                    // says nothing about the names in the comment
                }
            }
            node = node.parent();
        }
        final XiniSymbol.Item owner = type == null ? null : this.item(type.text(), XiniNamespace.TYPE);
        final List<ParamView> parameters = switch (XiniKind.of(declaration.kind())) {
            case FN_DECL -> {
                final FnDeclView function = new FnDeclView(declaration);
                yield function.parameters() == null ? List.of() : function.parameters().parameters();
            }
            case FN_ITEM -> ItemTexts.parameters(new FunctionItemView(declaration));
            case null, default -> List.of();
        };
        return new Near(section == null ? XiniPath.root() : section, owner, parameters);
    }

    /**
     * Finds what a name refers to.
     *
     * @param near what is near the documented declaration
     * @param name the name as written
     * @param start its offset in the file
     * @param form how the comment writes it
     * @return a site for each part that names something, empty when the last part names nothing
     */
    @NotNull
    private @Unmodifiable List<Site> resolve(@NotNull final Near near, @NotNull final String name, final int start,
                                             @NotNull final StrangerMarkdown.Mention.Form form) {
        if (name.length() > MAX_NAME) {
            return List.of();
        }
        final int separator = name.lastIndexOf("::");
        if (separator >= 0) {
            return this.member(name.substring(0, separator), name.substring(separator + 2), start);
        }
        if (name.indexOf('.') < 0) {
            final Span span = this.span(start, start + name.length());
            final Site site = this.parameter(near, name, span);
            if (site != null || form == StrangerMarkdown.Mention.Form.PARAMETER) {
                return site == null ? List.of() : List.of(site);
            }
            final Site member = near.owner() == null ? null : this.member(near.owner(), name, span);
            final Site found = member != null ? member : this.declared(name, span);
            if (found != null) {
                return List.of(found);
            }
        }
        final List<Site> path = this.path(near.section(), name, start);
        if (!path.isEmpty()) {
            return path;
        }
        final Site shipped = name.indexOf('.') < 0 ? this.shipped(name, this.span(start, start + name.length())) : null;
        return shipped != null ? List.of(shipped) : this.module(name, start);
    }

    /**
     * Finds the parameter of the documented function that has a name.
     *
     * @param near what is near the function
     * @param name the name
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site parameter(@NotNull final Near near, @NotNull final String name, @NotNull final Span span) {
        for (final ParamView parameter : near.parameters()) {
            final SyntaxToken token = parameter.nameToken();
            if (token != null && ScriptIdentifiers.normalize(token.text()).equals(ScriptIdentifiers.normalize(name))
                    && this.load.siteIn(this.file, token.range().start()) instanceof final Site.LocalName local) {
                return new Site.LocalName(local.parameter(), false, false, local.binding(), local.type(), span,
                        this.file);
            }
        }
        return null;
    }

    /**
     * Finds what a script of the file declares or imports under a name. Such a name goes before a key or a section of
     * the file, and one that only the library has goes behind them.
     *
     * @param name the name
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site declared(@NotNull final String name, @NotNull final Span span) {
        if (!ScriptIdentifiers.isIdentifier(name)) {
            return null;
        }
        final String normalized = ScriptIdentifiers.normalize(name);
        final Site type = this.type(normalized, span, false);
        if (type != null && !(type instanceof Site.BuiltInType)) {
            return type;
        }
        final XiniSymbol.Item item = this.item(normalized, XiniNamespace.VALUE);
        if (item != null) {
            return this.use(item, this.alias(normalized), span);
        }
        final String imported = this.scopes.preludeImport(this.file, normalized);
        if (imported == null) {
            return null;
        }
        return type != null ? type : this.value(imported, span);
    }

    /**
     * Finds the type, function or constructor that the library has under a name alone.
     *
     * @param name the name
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site shipped(@NotNull final String name, @NotNull final Span span) {
        if (!ScriptIdentifiers.isIdentifier(name)) {
            return null;
        }
        final String normalized = ScriptIdentifiers.normalize(name);
        final Site type = this.type(normalized, span, false);
        return type != null ? type : this.value(normalized, span);
    }

    /**
     * Finds the type that a name alone means.
     *
     * @param name the normalized name
     * @param span its place in the comment
     * @param owner whether {@code ::} follows, where a module can hide a type of the library
     * @return the site, or {@code null}
     */
    @Nullable
    private Site type(@NotNull final String name, @NotNull final Span span, final boolean owner) {
        final String builtIn = owner ? PreludeNames.typeBeforeModule(this.scopes, this.file, name,
                ModuleName.lookup(name))
                : PreludeNames.typeOf(this.scopes, this.file, name);
        final BuiltinDeclaration declaration = builtIn == null ? null
                : BuiltinSignatures.standard().typeDeclaration(builtIn);
        if (declaration != null) {
            return new Site.BuiltInType(declaration, false, span, this.file);
        }
        final XiniSymbol.Item item = this.item(name, XiniNamespace.TYPE);
        if (item != null) {
            return this.use(item, this.alias(name), span);
        }
        final QuantityDeclaration quantity = QuantitySites.resolve(this.load.load(), this.file, null, name);
        return quantity == null ? null : new Site.QuantityName(quantity, this.alias(name), span, this.file);
    }

    /**
     * Finds the function or constructor of the library that has a name.
     *
     * @param name the name in the library
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site value(@NotNull final String name, @NotNull final Span span) {
        if (!PreludeNames.isVisible(name, this.scopes.minor(this.file))) {
            return null;
        }
        final BuiltinSignatures signatures = BuiltinSignatures.standard();
        final BuiltinDeclaration constructor = signatures.constructorDeclaration(name);
        if (constructor != null) {
            return new Site.BuiltInName(Site.BuiltInName.Kind.CONSTRUCTOR, constructor, 0, span, this.file);
        }
        final BuiltinSignature function = signatures.function(name, this.scopes.minor(this.file));
        return function == null ? null : new Site.BuiltInName(Site.BuiltInName.Kind.FUNCTION, function.declaration(),
                function.minor(), span, this.file);
    }

    /**
     * Finds an item in the scope of the file.
     *
     * @param name the name
     * @param namespace whether a type or a value is meant
     * @return the item behind the name, or {@code null}
     */
    @Nullable
    private XiniSymbol.Item item(@NotNull final String name, @NotNull final XiniNamespace namespace) {
        return this.scopes.resolve(this.file, name, namespace).item();
    }

    /**
     * Returns the alias that a name alone writes.
     *
     * @param name the normalized name
     * @return the span of the alias in its {@code use} item, or {@code null} when the name is no alias
     */
    @Nullable
    private Span alias(@NotNull final String name) {
        final ScriptItems items = this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(this.load.load().key(), this.file));
        for (final ScriptItems.UseItem use : items.uses()) {
            if (use.aliasSpan() != null && use.localName().text().equals(name)) {
                return use.aliasSpan();
            }
        }
        return null;
    }

    /**
     * Makes the site of an item.
     *
     * @param item the item
     * @param alias the alias that is written, or {@code null}
     * @param span the place in the comment
     * @return the site
     */
    @NotNull
    private Site use(@NotNull final XiniSymbol.Item item, @Nullable final Span alias, @NotNull final Span span) {
        final QuantityDeclaration quantity = item.kind() != ItemKind.QUANTITY ? null
                : QuantitySites.declared(this.load.load(), item.file(), item.name().text());
        return quantity == null ? new Site.ItemUse(item, alias, span, this.file)
                : new Site.QuantityName(quantity, alias, span, this.file);
    }

    /**
     * Finds what stands behind the last {@code ::} of a name.
     *
     * @param owner what is written in front of it
     * @param name what is written behind it
     * @param start offset of the whole name
     * @return the sites, empty when the last part names nothing
     */
    @NotNull
    private @Unmodifiable List<Site> member(@NotNull final String owner, @NotNull final String name,
                                            final int start) {
        final int nameStart = start + owner.length() + 2;
        final Span span = this.span(nameStart, nameStart + name.length());
        final int separator = owner.lastIndexOf("::");
        final List<Site> found = new ArrayList<>();
        if (separator < 0 && ScriptIdentifiers.isIdentifier(owner)) {
            final Site type = this.type(ScriptIdentifiers.normalize(owner), this.span(start, start + owner.length()),
                    true);
            if (type != null) {
                found.add(type);
            }
        } else if (separator >= 0) {
            found.addAll(this.member(owner.substring(0, separator), owner.substring(separator + 2), start));
        }
        if (!found.isEmpty()) {
            final String last = ScriptIdentifiers.normalize(owner.substring(separator < 0 ? 0 : separator + 2));
            final String imported = separator < 0 ? this.scopes.preludeImport(this.file, last) : null;
            final Site member = this.member(found.getLast(), imported == null ? last : imported, name, span);
            if (member == null) {
                return List.of();
            }
            found.add(member);
            return List.copyOf(found);
        }
        final Site item = separator >= 0 || !ScriptIdentifiers.isIdentifier(name) ? null
                : this.exported(owner, ScriptIdentifiers.normalize(name), span);
        if (item == null) {
            return List.of();
        }
        found.addAll(this.moduleParts(owner, start));
        found.add(item);
        return List.copyOf(found);
    }

    /**
     * Finds the item of a module.
     *
     * @param module the name of the module as written
     * @param name the normalized name of the item
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site exported(@NotNull final String module, @NotNull final String name, @NotNull final Span span) {
        if (ScriptModuleNames.isPrelude(module)) {
            final BuiltinDeclaration type = CheckType.isBuiltInName(name)
                    ? BuiltinSignatures.standard().typeDeclaration(name) : null;
            return type == null ? this.value(name, span) : new Site.BuiltInType(type, false, span, this.file);
        }
        final ModuleName named = ModuleName.lookup(module);
        if (named == null) {
            return null;
        }
        for (final XiniNamespace namespace : List.of(XiniNamespace.TYPE, XiniNamespace.VALUE)) {
            final XiniSymbol.Item item = this.scopes.resolveQualifiedWithoutSuggestions(this.file,
                    named, name, namespace).item();
            if (item != null) {
                return this.use(item, null, span);
            }
        }
        final QuantityDeclaration quantity = QuantitySites.resolve(this.load.load(), this.file, module, name);
        return quantity == null ? null : new Site.QuantityName(quantity, null, span, this.file);
    }

    /**
     * Finds the member of what a site names.
     *
     * @param owner the site of the type
     * @param type the name of the type in the library, if it is one of the library
     * @param name the name of the member as written
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site member(@NotNull final Site owner, @NotNull final String type, @NotNull final String name,
                        @NotNull final Span span) {
        return switch (owner) {
            case final Site.ItemUse use -> this.member(use.item(), name, span);
            case final Site.QuantityName quantity -> {
                final QuantityDeclaration.UnitSite unit = QuantitySites.unit(quantity.declaration(), name);
                yield unit == null ? this.builtIn("quantity::" + name, span)
                        : new Site.UnitName(quantity.declaration(), unit, span, this.file, null, null, null);
            }
            case final Site.BuiltInType _ -> this.builtIn(type + "::" + name, span);
            default -> null;
        };
    }

    /**
     * Finds the variant, the field or the method that an own type has under a name.
     *
     * @param owner the type
     * @param name the name of the member as written
     * @param span its place in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site member(@NotNull final XiniSymbol.Item owner, @NotNull final String name, @NotNull final Span span) {
        final TypeTable types = this.load.load().evaluator().get(XiniScriptQueries.TYPE_TABLE, this.load.load().key());
        final CheckType alias = owner.kind() == ItemKind.TYPE_ALIAS ? types.alias(owner) : null;
        final XiniSymbol.Item type = alias == null || alias.declaration() == null ? owner : alias.declaration();
        final String normalized = ScriptIdentifiers.normalize(name);
        final TypeTable.EnumType variants = types.enumType(type);
        if (variants != null) {
            for (final TypeTable.Variant variant : variants.variants()) {
                if (variant.name().equals(normalized)) {
                    return new Site.VariantName(type, normalized, false, span, this.file);
                }
            }
        }
        final TypeTable.StructType fields = types.struct(type);
        if (fields != null) {
            for (final TypeTable.Field field : fields.fields()) {
                if (field.name().equals(normalized)) {
                    return new Site.FieldName(type, null, normalized, false, false, false, null, span, this.file);
                }
            }
        }
        final TypeTable.MethodType method = types.method(type, normalized);
        return method == null ? null
                : new Site.MethodName(type, normalized, method.hasSelf(), false, span, this.file);
    }

    /**
     * Finds a member of a type of the library that the version of the file has.
     *
     * @param name the type and the member with {@code ::} between them
     * @param span the place of the member in the comment
     * @return the site, or {@code null}
     */
    @Nullable
    private Site builtIn(@NotNull final String name, @NotNull final Span span) {
        final LibraryNames.Reference found = this.library.reference(name, "", null);
        // the library gives the number that orders versions, which is the file's minor version for every XINI 1
        if (found == null || this.library.minor(found.target()) > this.scopes.minor(this.file)) {
            return null;
        }
        final Site.BuiltInName.Kind kind = switch (found.kind()) {
            case final HighlightKind it when it.equals(HighlightKind.METHOD) -> Site.BuiltInName.Kind.METHOD;
            case final HighlightKind it when it.equals(HighlightKind.VARIABLE) -> Site.BuiltInName.Kind.CONSTANT;
            case final HighlightKind it when it.equals(HighlightKind.ENUM_MEMBER) ->
                    Site.BuiltInName.Kind.CONSTRUCTOR;
            default -> Site.BuiltInName.Kind.FUNCTION;
        };
        return new Site.BuiltInName(kind, found.target(), this.library.minor(found.target()), span, this.file);
    }

    /**
     * Finds the module that a name alone means.
     *
     * @param name the name as written
     * @param start its offset in the file
     * @return a site for each part of the name, empty when no module of the load has the name
     */
    @NotNull
    private @Unmodifiable List<Site> module(@NotNull final String name, final int start) {
        final ModuleName named = ModuleName.lookup(name);
        return named == null || this.scopes.module(this.file, named) == null
                ? List.of() : this.moduleParts(name, start);
    }

    /**
     * Makes the sites of the parts of a module name.
     *
     * @param module the name of a module
     * @param start its offset in the file
     * @return a site for each part
     */
    @NotNull
    private @Unmodifiable List<Site> moduleParts(@NotNull final String module, final int start) {
        final ModuleName named = ModuleName.lookup(module);
        final ResourceId target = named == null ? null : this.scopes.module(this.file, named);
        final List<Site> parts = new ArrayList<>();
        int from = 0;
        while (from <= module.length()) {
            final int dot = module.indexOf('.', from);
            final int to = dot < 0 ? module.length() : dot;
            parts.add(new Site.ModulePart(module, target, this.span(start + from, start + to), this.file, false,
                    false));
            from = to + 1;
        }
        return List.copyOf(parts);
    }

    /**
     * Finds the key or the section that a path means.
     *
     * @param section the section of the documented declaration
     * @param written the path as written
     * @param start its offset in the file
     * @return a site for each part that names something, empty when the last part names nothing
     */
    @NotNull
    private @Unmodifiable List<Site> path(@NotNull final XiniPath section, @NotNull final String written,
                                          final int start) {
        final String[] parts = written.split("\\.");
        int first = 0;
        XiniPath base = XiniPath.root();
        if (parts.length > 1) {
            if (parts[0].equals("root")) {
                first = 1;
            } else if (parts[0].equals("self")) {
                first = 1;
                base = section;
            } else if (parts[0].equals("super")) {
                base = section;
                while (first < parts.length && parts[first].equals("super")) {
                    base = base == null ? null : base.parent();
                    first++;
                }
            }
        }
        if (base == null || first == parts.length) {
            return List.of();
        }
        final List<XiniPath> bases = parts.length > 1 || section.isRoot() ? List.of(base) : List.of(section, base);
        for (final XiniPath above : bases) {
            final List<Site> found = this.path(above, parts, first, start, written.length());
            if (!found.isEmpty()) {
                return found;
            }
        }
        return List.of();
    }

    /**
     * Finds the key or the section below a path.
     *
     * @param base the path in front
     * @param parts the names as written
     * @param first index of the first name below {@code base}
     * @param start offset of the whole text in the file
     * @param length length of the whole text
     * @return a site for each part that names something, empty when the last part names nothing
     */
    @NotNull
    private @Unmodifiable List<Site> path(@NotNull final XiniPath base, @NotNull final String @NotNull [] parts,
                                          final int first, final int start, final int length) {
        final List<Site> found = new ArrayList<>();
        XiniPath path = base;
        int offset = start;
        for (int index = 0; index < parts.length; index++) {
            final Span part = this.span(offset, offset + parts[index].length());
            offset += parts[index].length() + 1;
            if (index < first) {
                continue;
            }
            final XiniPath below = path.length() >= XiniPath.MAX_LENGTH ? null : XiniPath.tryParse(parts[index]);
            if (below == null || below.length() != 1) {
                return List.of();
            }
            path = path.resolve(below);
            final boolean last = index == parts.length - 1;
            final Span whole = last ? this.span(start, start + length) : part;
            switch (this.target(path)) {
                case final ConfigurationTarget.Key key when last ->
                        found.add(new Site.KeyRead(key, whole, part, this.file));
                case final ConfigurationTarget.Section target ->
                        found.add(new Site.SectionRead(target, null, whole, part, this.file));
                case null, default -> {
                    if (last) {
                        return List.of();
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Finds what a path names in the configuration.
     *
     * @param path the path
     * @return the key or the section, or {@code null} when nothing declares it
     */
    @Nullable
    private ConfigurationTarget target(@NotNull final XiniPath path) {
        ConfigurationTarget target = this.paths.get(path);
        if (target != null || this.unknown.contains(path)) {
            return target;
        }
        final ConfigurationTarget.Key key = new ConfigurationTarget.Key(path, null);
        if (!this.load.occurrences(path).isEmpty()) {
            target = key;
        } else if (this.isLocal(path)) {
            target = new ConfigurationTarget.Key(path, this.file);
        } else if (!this.load.sections(path).isEmpty()) {
            target = new ConfigurationTarget.Section(path);
        } else if (this.load.function(key) != null) {
            target = key;
        }
        if (target == null) {
            this.unknown.add(path);
        } else {
            this.paths.put(path, target);
        }
        return target;
    }

    /**
     * Reports whether the file has a {@code local} key of a path.
     *
     * @param path the path
     * @return whether it has
     */
    private boolean isLocal(@NotNull final XiniPath path) {
        for (final Declaration local : this.load.locals(path)) {
            if (local.resource().equals(this.file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Makes a span of the file.
     *
     * @param start offset of its start
     * @param end offset of its end
     * @return the span
     */
    @NotNull
    private Span span(final int start, final int end) {
        final SourceId unit = this.document.unit().id();
        return new Span(unit, start, end);
    }

    /**
     * A name in a comment.
     *
     * @param span its place in the file, without brackets
     * @param name the name as written
     * @param form how the comment writes it
     * @param sites a site for each part that names something, empty when the name refers to nothing
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Mention(@NotNull Span span, @NotNull String name, @NotNull StrangerMarkdown.Mention.Form form,
                   @NotNull @Unmodifiable List<Site> sites) {
    }

    /**
     * What is near a documented declaration.
     *
     * @param section the section that holds it, or the section itself
     * @param owner the type that holds it, or the type itself; {@code null} without one
     * @param parameters the parameters of the function
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Near(@NotNull XiniPath section, @Nullable XiniSymbol.Item owner,
                        @NotNull @Unmodifiable List<ParamView> parameters) {
    }

    /**
     * The text of a comment without its marks, and where its lines stand in the file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Comment {

        /**
         * The text, with a line end behind each line.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Offset of each line in the text.
         */
        @NotNull
        private final List<Integer> lines = new ArrayList<>();

        /**
         * Offset of each line in the file.
         */
        @NotNull
        private final List<Integer> offsets = new ArrayList<>();

        /**
         * Creates an empty comment.
         */
        private Comment() {
        }

        /**
         * Adds a line.
         *
         * @param line the line with its mark
         * @param offset its offset in the file
         */
        private void add(@NotNull final String line, final int offset) {
            final boolean blank = line.length() > MARK_LENGTH
                    && (line.charAt(MARK_LENGTH) == ' ' || line.charAt(MARK_LENGTH) == '\t');
            final int content = blank ? MARK_LENGTH + 1 : MARK_LENGTH;
            this.lines.add(this.text.length());
            this.offsets.add(offset + content);
            this.text.append(line, Math.min(content, line.length()), line.length()).append('\n');
        }

        /**
         * Removes all lines.
         */
        private void clear() {
            this.text.setLength(0);
            this.lines.clear();
            this.offsets.clear();
        }

        /**
         * Reports whether the comment has no line.
         *
         * @return whether it has none
         */
        private boolean isEmpty() {
            return this.lines.isEmpty();
        }
    }
}
