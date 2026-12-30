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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.ModuleDoors;
import de.splatgames.aether.xini.lsp.analysis.WrittenTypes;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.DocLinks;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.lsp.internal.DocSignature;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.lsp.internal.StrangerMarkdown;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * One load of a provider call with the site indexes of the files it read.
 *
 * <p>Indexes are built lazily per file and kept with the model load, so a later request on unchanged files finds them
 * again; a caller closes the load when its call ends. Every range that this type hands out is a name site of its file
 * or the start of a whole file. Included files are never parsed by the host; their ranges are located through the
 * model's own text, which {@link XiniEditorLoad#locate(Span)} enters into the host's source map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NavigationLoad implements AutoCloseable {

    /**
     * The feature context of the provider call.
     */
    private final FeatureContext context;

    /**
     * The model load.
     */
    private final XiniEditorLoad load;

    /**
     * The resource of the context's own document.
     */
    private final ResourceId document;

    /**
     * What was built for the files of the load so far.
     */
    private final Indexes indexes;

    /**
     * Creates a navigation load.
     *
     * @param context the feature context of the provider call
     * @param load a loaded model load
     * @param document the resource of the context's own document
     */
    private NavigationLoad(@NotNull final FeatureContext context, @NotNull final XiniEditorLoad load,
                           @NotNull final ResourceId document) {
        this.context = context;
        this.load = load;
        this.document = document;
        this.indexes = load.kept(Indexes.class, Indexes::new);
    }

    /**
     * Opens the load of the context's own document.
     *
     * @param context the feature context of the provider call
     * @return the load, or {@code null} when the document does not resolve or the model did not read it
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static NavigationLoad open(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        context.cancellation().checkCancelled();
        return own(context, XiniEditorLoad.openForHelp(context));
    }

    /**
     * Takes a load of the context's own document.
     *
     * @param context the feature context of the provider call
     * @param load the open load, closed when it does not serve
     * @return the load, or {@code null} when the document does not resolve or the model did not read it
     * @since 0.2.0
     */
    @Nullable
    private static NavigationLoad own(@NotNull final FeatureContext context, @NotNull final XiniEditorLoad load) {
        final ResourceId document = load.document();
        if (!load.isLoaded() || document == null) {
            load.close();
            return null;
        }
        final XiniDocument read = load.graph().find(document);
        if (read == null || read.text().length() != context.unit().length()) {
            load.close();
            return null;
        }
        return new NavigationLoad(context, load, document);
    }

    /**
     * Opens the load of another root, which need not read the context's own document.
     *
     * <p>Only the files the load read are searched through it; its sites in the context's own document, when it reads
     * it, are placed like those of any other file.
     *
     * @param context the feature context of the provider call
     * @param root the root of the load
     * @return the load, or {@code null} when a path does not resolve or the model did not read the root
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static NavigationLoad openOther(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(root, "root");
        context.cancellation().checkCancelled();
        return other(context, XiniEditorLoad.openForHelp(context, root));
    }

    /**
     * Opens the load that a root would have if some of its files had another text.
     *
     * <p>Sites and diagnostics can be read from it, but no range: its spans count in the other texts.
     *
     * @param context the feature context of the provider call
     * @param root the root of the load
     * @param texts the texts to read in the place of what the host has, by file
     * @return the load, or {@code null} when a path does not resolve or the model did not read the root
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    static NavigationLoad openEdited(@NotNull final FeatureContext context, @NotNull final VfsPath root,
                                     @NotNull final Map<ResourceId, String> texts) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(root, "root");
        context.cancellation().checkCancelled();
        return other(context, XiniEditorLoad.openEdited(context, root, texts));
    }

    /**
     * Takes a load whose root need not be the context's own document.
     *
     * @param context the feature context of the provider call
     * @param load the open load, closed when it does not serve
     * @return the load, or {@code null} when a path does not resolve or the model did not read the root
     * @since 0.2.0
     */
    @Nullable
    private static NavigationLoad other(@NotNull final FeatureContext context, @NotNull final XiniEditorLoad load) {
        final ResourceId document = load.document();
        if (!load.isLoaded() || document == null) {
            load.close();
            return null;
        }
        return new NavigationLoad(context, load, document);
    }

    /**
     * Returns the request cancellation.
     *
     * @return the context's cancellation
     */
    @NotNull
    Cancellation cancellation() {
        return this.context.cancellation();
    }

    /**
     * Returns the context of the provider call.
     *
     * @return the context
     * @since 0.2.0
     */
    @NotNull
    FeatureContext context() {
        return this.context;
    }

    /**
     * Returns the text of a place.
     *
     * @param file a file of this load
     * @param span the place, in the text that this load reads
     * @return the text as written, empty when the load does not hold the file
     * @since 0.2.0
     */
    @NotNull
    String text(@NotNull final ResourceId file, @NotNull final Span span) {
        final XiniDocument document = this.load.graph().find(file);
        return document == null ? "" : document.text().substring(span.start(), span.end());
    }

    /**
     * Returns the model load.
     *
     * @return the load
     */
    @NotNull
    XiniEditorLoad load() {
        return this.load;
    }

    /**
     * Returns the resource of the context's own document.
     *
     * @return the document's resource
     */
    @NotNull
    ResourceId document() {
        return this.document;
    }

    /**
     * Returns the site index of a file, building it on first use.
     *
     * @param file a file of the load
     * @return the file's index, empty when the load did not read it
     */
    @NotNull
    SiteIndex index(@NotNull final ResourceId file) {
        SiteIndex index = this.indexes.sites.get(file);
        if (index == null) {
            index = SiteIndex.of(this.load, file);
            this.indexes.sites.put(file, index);
        }
        return index;
    }

    /**
     * Returns the elements with a syntax error in the context's own document, finding them on first use.
     *
     * @param read the parsed document
     * @return the broken elements
     */
    @NotNull
    BrokenElements broken(@NotNull final XiniDocument read) {
        BrokenElements broken = this.indexes.broken.get(this.document);
        if (broken == null) {
            broken = BrokenElements.of(this, read);
            this.indexes.broken.put(this.document, broken);
        }
        return broken;
    }

    /**
     * Ends the use of the load.
     */
    @Override
    public void close() {
        this.load.close();
    }

    /**
     * Finds the site at a caret offset of the context's own document.
     *
     * @param offset UTF-16 offset in the document
     * @return the site, or {@code null} when none is there
     */
    @Nullable
    Site siteAt(final int offset) {
        final SiteIndex index = this.indexes.sites.get(this.document);
        final Site site = index != null ? index.at(offset) : SiteIndex.at(this.load, this.document, offset);
        return site != null ? site : DocReferences.at(this, this.document, offset);
    }

    /**
     * Finds what a request about a name means at an offset: {@link #siteAt(int)}, and over the digits of a quantity
     * such as {@code 2g} the unit written behind them.
     *
     * @param offset UTF-16 offset in the document
     * @return the site, or {@code null} when none is there
     * @since 0.2.0
     */
    @Nullable
    Site meantAt(final int offset) {
        return this.siteAt(this.meantOffset(offset));
    }

    /**
     * Returns the offset at which a request about a name stands: over the digits of a quantity the start of the unit
     * written behind them, everywhere else the offset itself. A caret where one part of {@code 1kg500g} ends and the
     * next begins stays behind the unit that ends there.
     *
     * @param offset UTF-16 offset in the document
     * @return the offset that the request means
     * @since 0.2.0
     */
    int meantOffset(final int offset) {
        final Site site = this.siteAt(offset);
        if (site != null && !(site instanceof Site.KeyValue)) {
            return offset;
        }
        final Site unit = this.unitBehind(offset);
        return unit == null ? offset : unit.span().start();
    }

    /**
     * Finds the unit of the quantity part whose digits hold an offset.
     *
     * @param offset UTF-16 offset in the document
     * @return the site of the unit, or {@code null} when the character at the offset is no digit of a quantity
     * @since 0.2.0
     */
    @Nullable
    Site unitBehind(final int offset) {
        final XiniDocument shown = this.load.graph().find(this.document);
        if (shown == null) {
            return null;
        }
        final String text = shown.text();
        int letter = offset;
        while (letter < text.length() && isAmount(text.charAt(letter))) {
            letter++;
        }
        if (letter == offset || letter == text.length() || !Character.isLetter(text.charAt(letter))) {
            return null;
        }
        final Site unit = this.siteAt(letter);
        final Span amount = unit == null ? null : amount(unit);
        return amount != null && amount.start() <= offset && offset < amount.end() ? unit : null;
    }

    /**
     * Returns the digits in front of a unit.
     *
     * @param site a site
     * @return the span of the digits and the sign, or {@code null} for a site that names no unit
     * @since 0.2.0
     */
    @Nullable
    static Span amount(@NotNull final Site site) {
        return switch (site) {
            case Site.UnitName name -> name.amount();
            case Site.BuiltInUnit name -> name.amount();
            default -> null;
        };
    }

    /**
     * Finds the written value of a key that holds an offset.
     *
     * @param offset UTF-16 offset in the document
     * @return the site of the value, or {@code null} when the offset lies in none
     * @since 0.2.0
     */
    @Nullable
    Site valueAt(final int offset) {
        for (final Site site : this.index(this.document).all()) {
            if (site instanceof Site.KeyValue && site.span().start() <= offset && offset < site.span().end()) {
                return site;
            }
        }
        return null;
    }

    /**
     * Returns whether a character can belong to the amount before a unit.
     *
     * @param character the character
     * @return whether it is a digit, a sign, a point or a digit separator
     * @since 0.2.0
     */
    private static boolean isAmount(final char character) {
        return character >= '0' && character <= '9' || "+-._".indexOf(character) >= 0;
    }

    /**
     * Finds the site at an offset of a file, without the names in its comments.
     *
     * @param file a file of the load
     * @param offset UTF-16 offset in the file
     * @return the site, or {@code null} when none is there
     * @since 0.2.0
     */
    @Nullable
    Site siteIn(@NotNull final ResourceId file, final int offset) {
        final SiteIndex index = this.indexes.sites.get(file);
        return index != null ? index.at(offset) : SiteIndex.at(this.load, file, offset);
    }

    /**
     * Returns what the documentation comments of a file refer to, reading them on first use.
     *
     * <p>They are no sites of the index, as they do nothing in the file: a name that only a comment mentions is unused.
     *
     * @param file a file of the load
     * @return the sites in written order, empty when the load did not read the file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<Site> mentions(@NotNull final ResourceId file) {
        List<Site> mentions = this.indexes.mentions.get(file);
        if (mentions == null) {
            mentions = DocReferences.of(this, file).stream().flatMap(mention -> mention.sites().stream()).toList();
            this.indexes.mentions.put(file, mentions);
        }
        return mentions;
    }

    /**
     * Maps a site of the context's own document to its range in the host's text.
     *
     * @param site a site of the document
     * @return the range, or {@code null} when the host cannot place it
     */
    @Nullable
    TextRange ownRange(@NotNull final Site site) {
        return this.ownRange(site.span());
    }

    /**
     * Maps a span of the context's own document to its range in the host's text.
     *
     * @param span a model span of the document
     * @return the range, or {@code null} when the host cannot place it
     */
    @Nullable
    TextRange ownRange(@NotNull final Span span) {
        final Span host = this.load.hostSpan(span);
        if (host == null || !host.unit().equals(this.context.unit().id())) {
            return null;
        }
        return TextRange.of(host.start(), host.end());
    }

    /**
     * Locates a name in a file of the load.
     *
     * @param file the file that holds the name
     * @param name the key span or section path span
     * @return the host range, or {@code null} when the span is no name site of the file or cannot be placed
     */
    @Nullable
    FileRange name(@NotNull final ResourceId file, @NotNull final Span name) {
        return this.index(file).isName(name) ? this.load.locate(name) : null;
    }

    /**
     * Locates the last part of the name of a declared key.
     *
     * @param declaration a declaration of the load
     * @return the host range of the last part, with its quotes; {@code null} when the key is no name site of its file
     *         or cannot be placed
     * @since 0.2.0
     */
    @Nullable
    FileRange lastName(@NotNull final Declaration declaration) {
        final Span key = declaration.keySpan();
        final SiteIndex index = this.index(declaration.resource());
        final XiniDocument read = index.document();
        if (read == null || !index.isName(key)) {
            return null;
        }
        final SyntaxToken last = key.isEmpty() ? null
                : read.syntax().root().tokenAtOffset(key.end() - 1).preferRight();
        final int start = last == null ? key.start() : Math.max(key.start(), last.range().start());
        return this.load.locate(new Span(key.unit(), start, key.end()));
    }

    /**
     * Locates the start of a file of the load.
     *
     * @param file a file of the load
     * @return the empty host range at the file's start, or {@code null} when the load did not read the file
     */
    @Nullable
    FileRange start(@NotNull final ResourceId file) {
        final XiniDocument target = this.load.graph().find(file);
        return target == null ? null : this.load.locate(Span.empty(target.unit().id(), 0));
    }

    /**
     * Locates the script block around a name.
     *
     * @param file the file that holds the name
     * @param name the span of the name
     * @return the host range of the word {@code script}, or {@code null} when no block is around the name or the word
     *         cannot be placed
     * @since 0.2.0
     */
    @Nullable
    FileRange script(@NotNull final ResourceId file, @NotNull final Span name) {
        final XiniDocument read = this.index(file).document();
        if (read == null || name.end() > read.syntax().root().range().end()) {
            return null;
        }
        final SyntaxToken token = read.syntax().root().tokenAtOffset(name.start()).preferRight();
        if (token == null) {
            return null;
        }
        for (final SyntaxNode node : token.ancestors()) {
            if (node.kind().equals(XiniKind.SCRIPT_BLOCK.kind())) {
                final int start = node.range().start();
                return this.load.locate(new Span(name.unit(), start, start + "script".length()));
            }
        }
        return null;
    }

    /**
     * Returns the occurrences of a key in the load, in ascending rank.
     *
     * @param path the key path
     * @return the declaration chain's occurrences
     */
    @NotNull
    @Unmodifiable
    List<Declaration> occurrences(@NotNull final XiniPath path) {
        return this.load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, new KeyRef(this.load.key(), path))
                .occurrences();
    }

    /**
     * Returns the {@code local} definitions of a path, which stay out of the chain of occurrences.
     *
     * @param path the key path
     * @return the definitions in rank order
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<Declaration> locals(@NotNull final XiniPath path) {
        return this.load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, new KeyRef(this.load.key(), path))
                .locals();
    }

    /**
     * Returns the name that the header of a file gives its module.
     *
     * @param file a file, or {@code null}
     * @return the name, or {@code null} when the header gives none or the load does not read the file
     * @since 0.2.0
     */
    @Nullable
    String moduleName(@Nullable final ResourceId file) {
        if (file == null || this.load.graph().find(file) == null) {
            return null;
        }
        final ModuleName name = this.load.evaluator().get(XiniModelQueries.HEADER, new FileKey(this.load.key(), file))
                .moduleName();
        return name == null ? null : name.toString();
    }

    /**
     * Reports whether a file is a module, or none, under every condition.
     *
     * <p>Without a module {@code pub} means nothing, but a {@code #module} line in an inactive branch can give the file
     * one with other symbols.
     *
     * @param file the file
     * @return whether the load reads the file and its header names a module or holds no such line at all
     * @since 0.2.0
     */
    boolean isModuleKnown(@NotNull final ResourceId file) {
        final XiniDocument document = this.load.graph().find(file);
        return document != null && (this.moduleName(file) != null || !document.text().contains("#module"));
    }

    /**
     * Reports whether only its own file can use an item.
     *
     * @param item an item
     * @return whether its declaration is read and no {@code pub} can count under any condition
     * @since 0.2.0
     */
    boolean isPrivate(@NotNull final XiniSymbol.Item item) {
        if (!this.isModuleKnown(item.file())) {
            return false;
        }
        for (final ScriptItems.Declaration declaration : this.load.evaluator()
                .get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(this.load.key(), item.file())).declarations()) {
            if (declaration.symbol().equals(item)) {
                return !declaration.isPublic();
            }
        }
        return false;
    }

    /**
     * Locates the name that the header of a file gives its module.
     *
     * @param file a file of the load
     * @return the name, or the start of the file when its header names no module
     * @since 0.2.0
     */
    @Nullable
    FileRange module(@NotNull final ResourceId file) {
        final Span name = this.load.evaluator().get(XiniModelQueries.HEADER, new FileKey(this.load.key(), file))
                .moduleNameSpan();
        final FileRange range = name == null ? null : this.load.locate(name);
        return range == null ? this.start(file) : range;
    }

    /**
     * Returns the occurrences a declaration overrides, nearest first.
     *
     * @param declaration a declaration of the load
     * @return the lower occurrences of {@link #overriding(XiniPath)}, empty when it is the lowest or not among them
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Declaration> lower(@NotNull final Declaration declaration) {
        final List<Declaration> occurrences = this.overriding(declaration.path());
        for (int index = 0; index < occurrences.size(); index++) {
            final Declaration occurrence = occurrences.get(index);
            if (occurrence.resource().equals(declaration.resource())
                    && occurrence.ordinal() == declaration.ordinal()) {
                return occurrences.subList(0, index).reversed();
            }
        }
        return List.of();
    }

    /**
     * Returns the definition that a word {@code override} takes the place of, the nearest one below its file that
     * the model accepts.
     *
     * @param word the site of the word
     * @return the definition, or {@code null} without one or when the override is refused
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    Overridden overridden(@NotNull final Site.OverrideWord word) {
        return switch (word.what()) {
            case KEY -> this.overridden(Objects.requireNonNull(word.declaration(), "declaration"));
            case CHECK -> null;
            case SECTION -> this.below(word.file(), document -> this.section(document, word.path()));
            case FUNCTION -> this.function(word);
        };
    }

    /**
     * Returns the key definition that a declaration with {@code override} takes the place of.
     *
     * @param declaration a declaration of the load
     * @return the next lower occurrence of its chain, or {@code null} without one or when the override is refused
     * @since 0.2.0
     */
    @Nullable
    private Overridden overridden(@NotNull final Declaration declaration) {
        final List<Declaration> lower = this.lower(declaration);
        if (lower.isEmpty()) {
            return null;
        }
        final Declaration found = lower.getFirst();
        return new Overridden(found.path(), found.resource(), found.keySpan());
    }

    /**
     * Returns the function that a function with {@code override} takes the place of.
     *
     * @param word the site of the word in front of the function
     * @return the function, or {@code null} without one or when the override is refused
     * @since 0.2.0
     */
    @Nullable
    private Overridden function(@NotNull final Site.OverrideWord word) {
        final XiniDocument own = this.load.graph().find(word.file());
        if (own == null) {
            return null;
        }
        for (final SyntaxNode node : own.syntax().root().descendants()) {
            if (node.kind().equals(XiniKind.FN_ITEM.kind()) && node.range().start() <= word.span().start()
                    && word.span().end() <= node.range().end() && this.isRefused(own, node)) {
                return null;
            }
        }
        return this.below(word.file(), document -> this.function(document, word.path()));
    }

    /**
     * Returns the last function of a path in a file that is read and accepted.
     *
     * @param document the parsed file
     * @param path the path
     * @return the function, or {@code null} without one
     * @since 0.2.0
     */
    @Nullable
    private Overridden function(@NotNull final XiniDocument document, @NotNull final XiniPath path) {
        final ResourceId resource = Objects.requireNonNull(document.unit().resource(), "resource");
        final FileKey file = new FileKey(this.load.key(), resource);
        final ActiveItems active = this.load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final Map<Integer, XiniPath> headers =
                XiniPaths.headers(this.load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file));
        Overridden found = null;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            this.cancellation().checkCancelled();
            if (!node.kind().equals(XiniKind.FN_ITEM.kind())) {
                continue;
            }
            final FunctionItemView view = new FunctionItemView(node);
            final SyntaxToken name = view.nameToken();
            if (name != null && active.isActive(node.range().start())
                    && view.modifiers().stream().noneMatch(modifier -> modifier.keyword() == XiniKind.LOCAL)
                    && path.equals(XiniPaths.item(node, view.name(), headers)) && !this.isRefused(document, node)) {
                found = new Overridden(path, resource, name.span());
            }
        }
        return found;
    }

    /**
     * Reports whether the script layer refuses a function for how it overrides.
     *
     * <p>Functions are in no declaration chain, which answers the same for keys in {@link #overriding(XiniPath)}.
     *
     * @param document the file of the function
     * @param item the node of the function
     * @return whether an override error stands in it
     * @since 0.2.0
     */
    private boolean isRefused(@NotNull final XiniDocument document, @NotNull final SyntaxNode item) {
        for (final Diagnostic diagnostic : this.diagnostics()) {
            final Span anchor = diagnostic.anchorSpan();
            if (anchor != null && anchor.unit().equals(document.unit().id()) && diagnostic.severity() == Severity.ERROR
                    && (diagnostic.code() instanceof XiniOverrideCodes
                    || diagnostic.code() == XiniScriptCodes.OVERRIDE_CHANGES_KIND)
                    && anchor.start() >= item.range().start() && anchor.end() <= item.range().end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns where a file defines a section path: its last header, or without one the first key below the path.
     *
     * @param document the parsed file
     * @param path the section path
     * @return the definition, or {@code null} without one
     * @since 0.2.0
     */
    @Nullable
    private Overridden section(@NotNull final XiniDocument document, @NotNull final XiniPath path) {
        final ResourceId resource = Objects.requireNonNull(document.unit().resource(), "resource");
        final FileEntries entries =
                this.load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(this.load.key(), resource));
        Overridden found = null;
        for (final SectionDeclaration section : entries.sections()) {
            if (section.path().equals(path)) {
                found = new Overridden(path, resource, section.pathSpan());
            }
        }
        if (found != null) {
            return found;
        }
        for (final Declaration declaration : entries.declarations()) {
            if (declaration.path().length() > path.length() && declaration.path().startsWith(path)) {
                return new Overridden(path, resource, declaration.keySpan());
            }
        }
        return null;
    }

    /**
     * Searches the files below one, nearest first.
     *
     * @param file the file
     * @param search what a file holds, or {@code null}
     * @return the first find, or {@code null} without one
     * @since 0.2.0
     */
    @Nullable
    private Overridden below(@NotNull final ResourceId file,
                             @NotNull final Function<XiniDocument, Overridden> search) {
        final List<XiniDocument> documents = this.load.graph().documents();
        int rank = 0;
        while (rank < documents.size() && !file.equals(documents.get(rank).unit().resource())) {
            rank++;
        }
        for (int index = Math.min(rank, documents.size()) - 1; index >= 0; index--) {
            this.cancellation().checkCancelled();
            if (documents.get(index).unit().resource() == null) {
                continue;
            }
            final Overridden found = search.apply(documents.get(index));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Returns what the load reports, collecting it on first use.
     *
     * @return the diagnostics of the model and the script checks
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    DiagnosticList diagnostics() {
        DiagnosticList diagnostics = this.indexes.diagnostics;
        if (diagnostics == null) {
            final Set<Diagnostic> collected = new LinkedHashSet<>(this.load.evaluator()
                    .accumulated(XiniModelQueries.MODEL_CHECK, this.load.key(), Accumulator.DIAGNOSTICS));
            collected.addAll(this.load.evaluator()
                    .accumulated(XiniScriptQueries.SCRIPT_CHECK, this.load.key(), Accumulator.DIAGNOSTICS));
            diagnostics = DiagnosticList.of(collected.stream().map(MissingPieces::atLineEnd).toList());
            this.indexes.diagnostics = diagnostics;
        }
        return diagnostics;
    }

    /**
     * Returns the occurrences of a key that override one another, in ascending rank.
     *
     * <p>A file whose definition the override rules refuse takes no part, with none of its occurrences.
     *
     * @param path the key path
     * @return the occurrences of the accepted files; {@code local} definitions are not among them
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<Declaration> overriding(@NotNull final XiniPath path) {
        final DeclarationChain chain = this.load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN,
                new KeyRef(this.load.key(), path));
        if (chain.refused().isEmpty()) {
            return chain.occurrences();
        }
        final Set<ResourceId> refused = new HashSet<>();
        for (final Declaration declaration : chain.refused()) {
            refused.add(declaration.resource());
        }
        return chain.occurrences().stream()
                .filter(occurrence -> !refused.contains(occurrence.resource()))
                .toList();
    }

    /**
     * Returns the files that the load read.
     *
     * @return the files in ascending rank
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    Set<ResourceId> files() {
        final Set<ResourceId> files = new LinkedHashSet<>();
        for (final XiniDocument file : this.load.graph().documents()) {
            final ResourceId resource = file.unit().resource();
            if (resource != null) {
                files.add(resource);
            }
        }
        return Collections.unmodifiableSet(files);
    }

    /**
     * Returns the paths that the keys of a file have.
     *
     * @param file a file of the load
     * @return the paths, each once
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> paths(@NotNull final ResourceId file) {
        return this.load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(this.load.key(), file))
                .chainPaths();
    }

    /**
     * Returns every section header of a path in the files of the load, in graph order.
     *
     * @param path the section path
     * @return the section declarations
     */
    @NotNull
    List<SectionDeclaration> sections(@NotNull final XiniPath path) {
        final List<SectionDeclaration> found = new ArrayList<>();
        for (final XiniDocument file : this.load.graph().documents()) {
            this.cancellation().checkCancelled();
            final ResourceId resource = file.unit().resource();
            if (resource == null) {
                continue;
            }
            for (final SectionDeclaration section : this.load.evaluator()
                    .get(XiniModelQueries.FILE_ENTRIES, new FileKey(this.load.key(), resource)).sections()) {
                if (section.path().equals(path)) {
                    found.add(section);
                }
            }
        }
        return found;
    }

    /**
     * Returns the occurrences of the key a read names, the winner first and then from the top down.
     *
     * @param target the key the read names
     * @return the declarations, empty when the key is not defined
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Declaration> readTargets(@NotNull final ConfigurationTarget.Key target) {
        final List<Declaration> found = new ArrayList<>();
        for (final Declaration occurrence : this.occurrences(target.path())) {
            if (target.definingFile() == null || target.definingFile().equals(occurrence.resource())) {
                found.add(occurrence);
            }
        }
        if (found.isEmpty() && target.definingFile() != null) {
            // a local key belongs to its file only and is absent from the keys of the load
            for (final Declaration local : this.load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(this.load.key(), target.definingFile())).declarations()) {
                if (local.path().equals(target.path())) {
                    found.add(local);
                }
            }
        }
        if (found.isEmpty()) {
            return found;
        }
        final List<Declaration> ordered = new ArrayList<>(found.size());
        ordered.add(found.getLast());
        ordered.addAll(found.subList(0, found.size() - 1));
        return ordered;
    }

    /**
     * Returns the site that declares the section function a read names.
     *
     * @param target the key the read names
     * @return the declaring site, or {@code null} when no file of the load declares such a function
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    Site function(@NotNull final ConfigurationTarget.Key target) {
        Site found = null;
        for (final XiniDocument file : this.load.graph().documents()) {
            this.cancellation().checkCancelled();
            final ResourceId resource = file.unit().resource();
            if (resource != null && (target.definingFile() == null || target.definingFile().equals(resource))) {
                final Site declaration = this.index(resource).declared(target.path());
                found = declaration == null ? found : declaration;
            }
        }
        return found;
    }

    /**
     * Returns the site that declares the field, method, variant or local that a site names.
     *
     * @param site the site of the name
     * @return the declaring site, or {@code null} when no loaded file declares it or the site names something else
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    Site declared(@NotNull final Site site) {
        final ResourceId owner = switch (site) {
            case Site.FieldName field -> field.owner().file();
            case Site.MethodName method -> method.owner().file();
            case Site.VariantName variant -> variant.item().file();
            case Site.LocalName local -> local.file();
            default -> null;
        };
        final Object target = owner == null ? null : NameTarget.nominal(site);
        if (target == null) {
            return null;
        }
        final Site found = this.index(owner).declared(target);
        if (found != null || !(site instanceof Site.MethodName)) {
            return found;
        }
        // an impl block in another file of the module declares methods of the type too
        for (final ResourceId sibling : ModuleDoors.siblings(this.load, owner)) {
            final Site other = this.index(sibling).declared(target);
            if (other != null) {
                return other;
            }
        }
        return null;
    }

    /**
     * Describes a field: its type, the struct or variant around it, its documentation and its place.
     *
     * @param field the site of the field's name
     * @return the text, or {@code null} when no loaded file declares the field
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    DocPage fieldHover(@NotNull final Site.FieldName field) {
        final TypeTable types = this.types();
        final String owner = ScriptSites.nameOf(this.load, field.owner());
        final List<TypeTable.Field> fields;
        if (field.variant() == null) {
            final TypeTable.StructType struct = types.struct(field.owner());
            fields = struct == null ? List.of() : struct.fields();
        } else {
            final TypeTable.EnumType type = types.enumType(field.owner());
            fields = type == null ? List.of() : type.variants().stream()
                    .filter(variant -> variant.name().equals(field.variant()))
                    .findFirst().map(TypeTable.Variant::fields).orElse(List.of());
        }
        final Site declaration = this.declared(field);
        final Integer line = declaration == null ? null : this.line(declaration.file(), declaration.span());
        if (owner == null || line == null
                || field.declaration() && !declaration.span().equals(field.span())) {
            // a repeated declaration of a name has no type of its own in the table, so it answers nothing
            return null;
        }
        for (final TypeTable.Field candidate : fields) {
            if (candidate.name().equals(field.name())) {
                return this.noted(new HoverPages(this).member(DocPage.Kind.FIELD, field.name(),
                                XiniSemanticTokens.FIELD, WrittenTypes.at(": " + candidate.type().name(),
                                        this.text(declaration.file()), declaration.span().end()),
                                field.variant() == null ? owner : owner + "::" + field.variant(), declaration.file(),
                                declaration.span()), ((Site.FieldName) declaration).documentation(), declaration);
            }
        }
        return null;
    }

    /**
     * Describes an enum variant: the variant with its payload and documentation, and its enum.
     *
     * @param variant the site of the variant's name
     * @return the text, or {@code null} when no loaded file declares the variant
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    DocPage variantHover(@NotNull final Site.VariantName variant) {
        final TypeTable.EnumType type = this.types().enumType(variant.item());
        final String owner = ScriptSites.nameOf(this.load, variant.item());
        final Site declaration = this.declared(variant);
        final Integer line = declaration == null ? null : this.line(declaration.file(), declaration.span());
        if (type == null || owner == null || line == null) {
            return this.itemHover(variant.item());
        }
        for (final TypeTable.Variant candidate : type.variants()) {
            if (candidate.name().equals(variant.name())) {
                return this.noted(new HoverPages(this).member(DocPage.Kind.VARIANT, candidate.name(),
                        HighlightKind.ENUM_MEMBER, WrittenTypes.at(payload(candidate),
                        this.text(declaration.file()), declaration.span().end()), owner, declaration.file(),
                        declaration.span()), this.variantDocumentation(declaration), declaration);
            }
        }
        return this.itemHover(variant.item());
    }

    /**
     * Adds the documentation of a member to its page.
     *
     * @param page the page
     * @param documentation the text of the comment, or {@code null} without one
     * @param declaration the site that declares the member
     * @return the page, with the text if there is one
     * @since 0.2.0
     */
    @NotNull
    private DocPage noted(@NotNull final DocPage page, @Nullable final String documentation,
                          @NotNull final Site declaration) {
        if (documentation == null) {
            return page;
        }
        final DocLinks links = DocReferences.links(this, declaration.file(), declaration.span());
        return page.withText(StrangerMarkdown.description(documentation, links),
                StrangerMarkdown.line(documentation, links));
    }

    /**
     * Writes the payload of a variant as a script declares it.
     *
     * @param variant the variant
     * @return the empty text, the types in parentheses or the fields in braces
     * @since 0.2.0
     */
    @NotNull
    static String payload(@NotNull final TypeTable.Variant variant) {
        final List<String> parts = new ArrayList<>();
        for (final TypeTable.Field field : variant.fields()) {
            parts.add(variant.form() == TypeTable.Form.STRUCT ? field.name() + ": " + field.type().name()
                    : field.type().name());
        }
        return switch (variant.form()) {
            case UNIT -> "";
            case TUPLE -> "(" + String.join(", ", parts) + ")";
            case STRUCT -> " { " + String.join(", ", parts) + " }";
        };
    }

    /**
     * Reads the documentation comment in front of the variant that a site declares.
     *
     * @param declaration the declaring site
     * @return the documentation, or {@code null} when the variant has none
     * @since 0.2.0
     */
    @Nullable
    private String variantDocumentation(@NotNull final Site declaration) {
        final ScriptSyntax syntax = this.load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                new FileKey(this.load.key(), declaration.file()));
        if (syntax.tree() == null) {
            return null;
        }
        final SyntaxToken name = syntax.tree().root().tokenAtOffset(declaration.span().start()).right();
        return name == null || name.parent() == null ? null : ScriptSites.documentation(name.parent());
    }

    /**
     * Describes a method or associated function: its signature and its place.
     *
     * @param method the site of the name
     * @return the text, or {@code null} when no loaded file declares the method
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    DocPage methodHover(@NotNull final Site.MethodName method) {
        final TypeTable.MethodType type = this.types().method(method.owner(), method.name());
        final String owner = ScriptSites.nameOf(this.load, method.owner());
        final Site declaration = this.declared(method);
        final Integer line = declaration == null ? null : this.line(declaration.file(), declaration.span());
        return type == null || owner == null || line == null ? null
                : new HoverPages(this).item(DocPage.Kind.METHOD, type.signature().toString(), owner,
                declaration.file(), declaration.span());
    }

    /**
     * Returns the types that the scripts of the load declare.
     *
     * @return the type table
     * @since 0.2.0
     */
    @NotNull
    private TypeTable types() {
        return this.load.evaluator().get(XiniScriptQueries.TYPE_TABLE, this.load.key());
    }

    /**
     * Returns the text that a site covers.
     *
     * @param site a site of the requested document
     * @return the written text, or an empty text when the document does not reach that far
     * @since 0.2.0
     */
    @NotNull
    String written(@NotNull final Site site) {
        final XiniDocument read = this.load.graph().find(site.file());
        return read == null || site.span().end() > read.text().length() ? ""
                : read.text().substring(site.span().start(), site.span().end());
    }

    /**
     * Returns the text of a file.
     *
     * @param file the file
     * @return the text, empty when the load did not read the file
     * @since 0.2.0
     */
    @NotNull
    String text(@NotNull final ResourceId file) {
        final XiniDocument read = this.load.graph().find(file);
        return read == null ? "" : read.text();
    }

    /**
     * Finds the declaration of a script item among the items of its file.
     *
     * @param item the item
     * @return the declaration, or {@code null} when the load did not read the item's file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    ScriptItems.Declaration declaration(@NotNull final XiniSymbol.Item item) {
        if (this.load.graph().find(item.file()) == null) {
            return null;
        }
        final ScriptItems items = this.load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(this.load.key(), item.file()));
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            if (declaration.symbol().equals(item)) {
                return declaration;
            }
        }
        return null;
    }

    /**
     * Locates a declaration of the standard library in the library text that the host serves.
     *
     * <p>The host reads the text of a target through its own loader, so a host that serves no library, or an open
     * buffer that differs from the library, has no place for the declaration.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @return the whole declaration with its name as focus, or {@code null} when the host has no equal text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    static NavigationTarget library(@NotNull final FeatureContext context,
                                    @NotNull final BuiltinDeclaration declaration) {
        final ResourceId source = declaration.source();
        final LibraryPart part = LibraryTexts.find(source);
        if (part == null || !(context.resolver().load(source, context.cancellation())
                instanceof final LoadResult.Loaded loaded) || !loaded.text().asString().equals(part.text())) {
            return null;
        }
        try {
            final SourceUnit unit = context.unit().map()
                    .addRoot(SourceText.of(source.canonical(), part.text()), source);
            final FileRange range = context.locate(
                    new Span(unit.id(), declaration.range().start(), declaration.range().end()));
            return range == null ? null
                    : new NavigationTarget(range.file(), declaration.range(), declaration.name());
        } catch (final IllegalArgumentException | SourceLimitException exception) {
            return null;
        }
    }

    /**
     * Describes a declaration of the standard library: its signature, its documentation and the version that added
     * it.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @param minor the minor version of the language that added it
     * @return the page, or {@code null} when the library has no such part
     * @since 0.2.0
     */
    @Nullable
    static DocPage libraryHover(@NotNull final FeatureContext context,
                                @NotNull final BuiltinDeclaration declaration, final int minor) {
        final LibraryPart part = LibraryTexts.find(declaration.source());
        if (part == null) {
            return null;
        }
        final String head = SourceLibrary.signature(LibraryDoc.head(part.text(), declaration.range()));
        return LibraryMarkdown.page(kind(head), head, LibraryDoc.of(part.text(), declaration.range()), minor,
                declaration.source(), HoverPages.place(context, declaration), name -> {
                    final BuiltinDeclaration type = BuiltinSignatures.standard().typeDeclaration(name);
                    return type == null ? null : HoverPages.place(context, type);
                }, DeclarationLinks.shipped(context, declaration.source()));
    }

    /**
     * Finds what a declaration of the library declares.
     *
     * <p>A quantity type and a unit have no case: the names that a text of the library offers do not include them, so
     * their heads do not arrive here, and the page of a unit that a file uses is built from the loaded declaration.
     *
     * @param head the declaration without its body
     * @return its kind
     * @since 0.2.0
     */
    @NotNull
    static DocPage.Kind kind(@NotNull final String head) {
        final String declared = head.startsWith("pub ") ? head.substring(4).stripLeading() : head;
        return declared.startsWith("const ") ? DocPage.Kind.CONSTANT
                : declared.startsWith("enum ") ? DocPage.Kind.ENUM
                : declared.startsWith("struct ") ? DocPage.Kind.STRUCT
                : declared.startsWith("type ") ? DocPage.Kind.TYPE
                : declared.contains("(self") || declared.contains("(mut self") ? DocPage.Kind.METHOD
                : DocPage.Kind.FUNCTION;
    }

    /**
     * Describes a module of the standard library: its header line, the documentation of its {@code module.xini} and the
     * version that added it.
     *
     * <p>The prelude is named {@value ReservedModules#PRELUDE} everywhere, a capability module by its bare name such
     * as {@code clock}. A bare name counts only for a module that the host provides; the modules written in XINI are
     * reached with their full path, so a bare {@code checks} that no file declares has no page. The page has the name
     * of the module as its place and not the address of the file.
     *
     * @param context context of the request
     * @param part the module name under the caret
     * @return the page, or {@code null} when the name is no library module, or is a bare name in a {@code use}
     *         declaration, which names a file that is loaded
     * @since 0.2.0
     */
    @Nullable
    static DocPage libraryModuleHover(@NotNull final FeatureContext context,
                                      @NotNull final Site.ModulePart part) {
        final boolean prelude = ReservedModules.isPrelude(part.module());
        if (part.target() != null
                || !prelude && (part.imported() || !ReservedModules.isReserved(part.module()))) {
            return null;
        }
        final String module = "xini:" + (prelude ? "prelude" : part.module());
        for (final LibraryPart text : LibraryTexts.parts()) {
            if (text.resource().canonical().equals(module + "/module")) {
                return LibraryMarkdown.page(DocPage.Kind.MODULE, "#module xini." + text.module(),
                        LibraryDoc.file(text.text()), LibraryTexts.moduleMinor(text), ResourceId.parse(module), null,
                        DocSignature.NO_PLACES, DeclarationLinks.shipped(context, text.resource()));
            }
        }
        return null;
    }

    /**
     * Describes a script item: its signature when it is a function, otherwise its declaration, and its place.
     *
     * @param item the item
     * @return the page, or {@code null} when the declaration is not found
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    DocPage itemHover(@NotNull final XiniSymbol.Item item) {
        final ScriptItems.Declaration declaration = this.declaration(item);
        final XiniDocument file = this.load.graph().find(item.file());
        final String name = ScriptSites.nameOf(this.load, item);
        if (declaration == null || file == null || name == null) {
            return null;
        }
        final FunctionSignature signature = item.kind() == ItemKind.FN || item.kind() == ItemKind.EXTERN_FN
                ? this.types().signature(item)
                : null;
        final String head = signature != null ? signature.toString()
                : HoverPages.head(file.text(), TextRange.of(declaration.span().start(), declaration.span().end()));
        return new HoverPages(this).item(switch (item.kind()) {
            case CONST -> DocPage.Kind.CONSTANT;
            case STRUCT -> DocPage.Kind.STRUCT;
            case ENUM -> DocPage.Kind.ENUM;
            case TYPE_ALIAS -> DocPage.Kind.TYPE;
            default -> DocPage.Kind.FUNCTION;
        }, head.isEmpty() ? name : head, null, item.file(), declaration.nameSpan());
    }

    /**
     * Returns the one-based line of a span's start in a file of the load.
     *
     * @param file the file
     * @param span a span in the file's model unit
     * @return the line, or {@code null} when the load did not read the file or the span lies elsewhere
     */
    @Nullable
    Integer line(@NotNull final ResourceId file, @NotNull final Span span) {
        final XiniDocument read = this.load.graph().find(file);
        if (read == null || !span.unit().equals(read.unit().id()) || span.start() > read.text().length()) {
            return null;
        }
        return read.unit().text().lines().lineOf(span.start()) + 1;
    }

    /**
     * What is built per file and kept with the model load.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Indexes {

        /**
         * The site indexes by file.
         */
        private final Map<ResourceId, SiteIndex> sites = new HashMap<>();

        /**
         * The elements with a syntax error by file.
         */
        private final Map<ResourceId, BrokenElements> broken = new HashMap<>();

        /**
         * What the documentation comments refer to, by file.
         *
         * @since 0.2.0
         */
        private final Map<ResourceId, List<Site>> mentions = new HashMap<>();

        /**
         * What the load reports.
         *
         * @since 0.2.0
         */
        private DiagnosticList diagnostics;

        /**
         * Creates an empty set of indexes.
         */
        private Indexes() {
        }
    }

    /**
     * A definition that another one overrides.
     *
     * @param path its path
     * @param file its file
     * @param name the span of its name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Overridden(@NotNull XiniPath path, @NotNull ResourceId file, @NotNull Span name) {
    }
}
