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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.lsp.internal.DocPageJson;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Describes the name under the caret: where it is declared, its declaration, its documentation and further facts.
 *
 * <p>A key shows its value as written and the occurrences it overrides; an include path the file it names or why it
 * failed; a quantity type its units; a unit its factor, and in a literal the value of the literal. A symbol shows its
 * value and where it comes from; {@code override} what it overrides; a directive and {@code @allow} what they do. A
 * name of the standard library shows its declaration and its documentation there. In a file with documentation
 * comments, a declaration shows its own. Only the load of the requesting document and the library are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniHover implements HoverProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniHover INSTANCE = new XiniHover();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniHover() {
    }

    /**
     * Returns the hover at a caret offset of the context's document.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the hover, or {@code null} when no site is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public Hover hover(@NotNull final FeatureContext context,
                       @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        final Page page = page(context, offset);
        return page == null ? null : new Hover(page.range, Markup.markdown(page.contents.markdown()));
    }

    /**
     * Returns the parts of the documentation at a caret offset of the context's document.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the documentation and the range it belongs to, or {@code null} when no site is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    public static Page page(@NotNull final FeatureContext context,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        Objects.requireNonNull(context, "context");
        final LibrarySites sites = LibrarySites.of(context);
        if (sites != null) {
            return sites.hover(context, offset);
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return null;
            }
            // over the digits of a quantity the key is described, over its unit the unit
            final Site unit = load.unitBehind(offset);
            final Site site = unit == null ? load.siteAt(offset) : load.valueAt(offset);
            if (site == null) {
                return null;
            }
            final Span digits = unit == null ? null : NavigationLoad.amount(unit);
            final TextRange range = digits == null ? load.ownRange(site) : load.ownRange(digits);
            if (range == null) {
                return null;
            }
            final DocPage contents = contents(load, site);
            return contents == null ? null : new Page(range, contents);
        }
    }

    /**
     * Describes a site, with the documentation of what it names where there is one.
     *
     * @param load the load of the request
     * @param site the site under the caret
     * @return the contents, or {@code null} for a site that answers nothing
     * @since 0.2.0
     */
    @Nullable
    private static DocPage contents(@NotNull final NavigationLoad load, @NotNull final Site site) {
        final DocView docs = new DocView(load);
        final HoverPages pages = new HoverPages(load);
        return switch (site) {
            case Site.KeyName name -> key(load, name.declaration());
            case Site.KeyValue value -> unlinked(key(load, value.declaration()));
            case Site.SectionName name -> section(load, name.section());
            case Site.KeyRead read -> read(load, read.target());
            case Site.KeyWrite write -> read(load, write.target());
            case Site.SectionRead read -> {
                final List<SectionDeclaration> sections = load.sections(read.target().path());
                yield sections.isEmpty() ? HoverPages.section(read.target().path())
                        : section(load, sections.getFirst());
            }
            case Site.ItemUse use -> item(load, use.item());
            case Site.ItemName name -> item(load, name.item());
            case Site.MethodName method -> {
                final Site declaration = load.declared(method);
                yield docs.item(load.methodHover(method), method.owner().file(),
                        declaration == null ? null : declaration.span());
            }
            case Site.ModulePart part -> {
                final DocPage library = NavigationLoad.libraryModuleHover(load.context(), part);
                yield library != null ? library
                        : docs.module(pages.module(part.module(), part.target()), part.target());
            }
            case Site.HeaderName name -> name.module()
                    ? docs.module(pages.module(name.name(), name.file()), name.file())
                    : docs.declaration(pages.worded(DocPage.Kind.SYMBOL, "#define ", name.name(), name.file(),
                            name.span()), name.file(), name.span());
            case Site.CallName call -> call(load, call);
            case Site.QuantityName name -> docs.declaration(pages.quantity(name.declaration()),
                    name.declaration().resource(), name.declaration().nameSpan());
            case Site.UnitName unit -> docs.declaration(pages.unit(unit), unit.declaration().resource(),
                    unit.unit().nameSpan());
            case Site.BuiltInName name ->
                    NavigationLoad.libraryHover(load.context(), name.declaration(), name.minor());
            case Site.BuiltInType type -> NavigationLoad.libraryHover(load.context(), type.declaration(), 0);
            case Site.VariantName variant -> load.variantHover(variant);
            case Site.FieldName field -> load.fieldHover(field);
            case Site.LocalName local -> pages.local(local);
            case Site.IncludePath include -> pages.include(include.edge());
            case Site.BuiltInUnit unit -> pages.builtInUnit(unit);
            case Site.Wildcard _ -> HoverPages.word("_", XiniSemanticTokens.WILDCARD,
                    "Matches anything and binds nothing.");
            case Site.SymbolUse use -> use.define() == null ? pages.symbol(use)
                    : docs.declaration(pages.symbol(use), use.file(), use.define());
            case Site.DirectiveWord word -> pages.directive(word);
            case Site.OverrideWord word -> pages.override(word);
            case Site.AllowAttribute attribute -> HoverPages.allow(attribute.lints());
        };
    }

    /**
     * Returns the documentation of a key as its value shows it: the file and line of the declaration stay as text and
     * lead nowhere, since a value is not a use of its key and an editor follows such a place.
     *
     * @param page the documentation of the key
     * @return the documentation without the place to jump to
     * @since 0.2.0
     */
    @NotNull
    private static DocPage unlinked(@NotNull final DocPage page) {
        final DocPage.Place foot = page.foot();
        return foot == null ? page : new DocPage(page.kind(), page.place(), page.signature(), page.deprecated(),
                page.text(), page.summary(), page.rows(), new DocPage.Place(foot.text(), null), page.since());
    }

    /**
     * Describes a section.
     *
     * @param load the load of the request
     * @param section the declaration of the section
     * @return the contents
     * @since 0.2.0
     */
    @Nullable
    private static DocPage section(@NotNull final NavigationLoad load, @NotNull final SectionDeclaration section) {
        return new DocView(load).declaration(new HoverPages(load).section(section), section.resource(),
                section.pathSpan());
    }

    /**
     * Describes a script item.
     *
     * @param load the load of the request
     * @param item the item
     * @return the contents, or {@code null} when its declaration is not found
     * @since 0.2.0
     */
    @Nullable
    private static DocPage item(@NotNull final NavigationLoad load, @NotNull final XiniSymbol.Item item) {
        final ScriptItems.Declaration declaration = load.declaration(item);
        return new DocView(load).item(load.itemHover(item), item.file(),
                declaration == null ? null : declaration.nameSpan());
    }

    /**
     * Describes the function or check that a section declares.
     *
     * @param load the navigation load
     * @param call the site of the name
     * @return the contents, or {@code null} for a call that the checker does not resolve
     * @since 0.2.0
     */
    @Nullable
    private static DocPage call(@NotNull final NavigationLoad load, @NotNull final Site.CallName call) {
        if (!call.declaration()) {
            return null;
        }
        return call.key() != null ? function(load, call.key(), call)
                : new DocView(load).declaration(new HoverPages(load).worded(DocPage.Kind.CHECK, "check ",
                        load.written(call), call.file(), call.span()), call.file(), call.span());
    }

    /**
     * Describes a key that a script reads or assigns: the declaration that wins, or the path of the key when no
     * declaration defines it.
     *
     * @param load the load of the request
     * @param target the key the script names
     * @return the contents, or {@code null} when the winning declaration's file is not parsed
     */
    @Nullable
    private static DocPage read(@NotNull final NavigationLoad load, @NotNull final ConfigurationTarget.Key target) {
        final List<Declaration> targets = load.readTargets(target);
        if (!targets.isEmpty()) {
            return key(load, targets.getFirst());
        }
        final Site function = load.function(target);
        return function == null ? HoverPages.key(target.path()) : function(load, target.path(), function);
    }

    /**
     * Describes the function that a section declares.
     *
     * @param load the load of the request
     * @param path the path of the function
     * @param function the site of its name
     * @return the contents, or {@code null} when its file is not loaded
     * @since 0.2.0
     */
    @Nullable
    private static DocPage function(@NotNull final NavigationLoad load, @NotNull final XiniPath path,
                                    @NotNull final Site function) {
        return new DocView(load).declaration(new HoverPages(load).function(path, function), function.file(),
                function.span());
    }

    /**
     * Describes a key declaration.
     *
     * @param load the load of the request
     * @param declaration the declaration under the caret
     * @return the contents, or {@code null} when the declaration's file is not parsed
     */
    @Nullable
    static DocPage key(@NotNull final NavigationLoad load, @NotNull final Declaration declaration) {
        final XiniDocument document = load.load().graph().find(declaration.resource());
        if (document == null) {
            return null;
        }
        final DeclaredType declared = QuantitySites.declaredType(load.load(), declaration);
        final XiniType quantity = declared.quantity() == null ? null : declared.type();
        final KeyFacts facts = load.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(load.load().key(), declaration.resource()), declaration.path()));
        return new DocView(load).key(new HoverPages(load).key(declaration, document, load.lower(declaration),
                quantity), declaration, facts.deprecated());
    }

    /**
     * The documentation at a caret.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Page {

        /**
         * The range of the name under the caret.
         */
        @NotNull
        private final TextRange range;

        /**
         * The parts of the documentation.
         */
        @NotNull
        private final DocPage contents;

        /**
         * Creates the documentation of a name.
         *
         * @param range the range of the name under the caret
         * @param contents the parts of the documentation
         */
        Page(@NotNull final TextRange range, @NotNull final DocPage contents) {
            this.range = range;
            this.contents = contents;
        }

        /**
         * Returns the range of the name under the caret.
         *
         * @return the range
         */
        @NotNull
        @Contract(pure = true)
        public TextRange range() {
            return this.range;
        }

        /**
         * Writes the parts of the documentation as JSON.
         *
         * @param name the range of the name as an editor counts it, or {@code null} to leave it out
         * @param locations finds the address and the position of a place
         * @return the object
         * @throws NullPointerException if {@code locations} is {@code null}
         */
        @NotNull
        public JsonObject json(@Nullable final LspRange name,
                               @NotNull final Function<FileRange, LspLocation> locations) {
            return DocPageJson.write(this.contents, name, locations);
        }
    }
}
