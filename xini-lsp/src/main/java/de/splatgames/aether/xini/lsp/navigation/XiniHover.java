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
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Describes the key, section, include, script item, quantity type or unit under the caret in plain text, and a
 * built-in name or a declaration with a documentation comment in Markdown.
 *
 * <p>A key shows its path and type, its value as written, its effective modifiers, where it is declared and the
 * occurrences it overrides; a section its path, modifiers and place; an include path the file it names or why it
 * failed; a quantity type its base type and units; a unit its factor, or in a literal the literal's count in base
 * units. A symbol shows its value and where it comes from, but no value when a secret uses it; {@code override} what
 * it overrides; a directive and {@code @allow} what they do. A built-in function, method, constant, constructor or
 * type shows its declaration and its documentation from the standard library. In a file with documentation comments, a
 * declaration shows its own below the same facts. A secret key shows {@code ***} as its value, also where a
 * documentation repeats it, and no hover starts inside a masked range. Only the load of the requesting document and
 * the library are read.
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
        Objects.requireNonNull(context, "context");
        final LibrarySites sites = LibrarySites.of(context);
        if (sites != null) {
            return sites.hover(offset);
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return null;
            }
            final Site site = load.siteAt(offset);
            if (site == null) {
                return null;
            }
            final TextRange range = load.ownRange(site);
            if (range == null) {
                return null;
            }
            final Markup contents = contents(load, site);
            return contents == null ? null : new Hover(range, contents);
        }
    }

    /**
     * Describes a site, with the documentation of what it names where there is one.
     *
     * @param load the load of the request
     * @param site the site under the caret
     * @return the contents, or {@code null} for a site that answers nothing
     */
    @Nullable
    private static Markup contents(@NotNull final NavigationLoad load, @NotNull final Site site) {
        final DocView docs = new DocView(load);
        return switch (site) {
            case Site.KeyName name -> key(load, name.declaration());
            case Site.KeyValue value -> key(load, value.declaration());
            case Site.SectionName name -> section(docs, name.section());
            case Site.KeyRead read -> read(load, read.target());
            case Site.KeyWrite write -> read(load, write.target());
            case Site.SectionRead read -> {
                final List<SectionDeclaration> sections = load.sections(read.target().path());
                yield sections.isEmpty() ? Markup.plaintext("section " + read.target().path())
                        : section(docs, sections.getFirst());
            }
            case Site.ItemUse use -> item(load, use.item());
            case Site.ItemName name -> item(load, name.item());
            case Site.MethodName method -> {
                final Site declaration = load.declared(method);
                yield docs.item(load.methodHover(method), method.owner().file(),
                        declaration == null ? null : declaration.span());
            }
            case Site.ModulePart part -> {
                final String library = NavigationLoad.libraryModuleHover(part);
                yield library != null ? Markup.markdown(library) : docs.module(HoverText.module(part), part.target());
            }
            case Site.HeaderName name -> name.module()
                    ? docs.module(HoverText.module(name.name(), name.file()), name.file())
                    : symbol(load, name);
            case Site.CallName call -> call(load, call);
            case Site.QuantityName name -> {
                final QuantityDeclaration type = name.declaration();
                final Integer line = load.line(type.resource(), type.nameSpan());
                yield line == null ? null
                        : docs.declaration(HoverText.quantity(type, line), type.resource(), type.nameSpan(), false);
            }
            case Site.UnitName unit -> docs.declaration(HoverText.unit(unit), unit.declaration().resource(),
                    unit.unit().nameSpan(), false);
            case Site.BuiltInName name -> markdown(NavigationLoad.libraryHover(name.declaration(), name.minor()));
            case Site.BuiltInType type -> markdown(NavigationLoad.libraryHover(type.declaration(), 0));
            case Site.VariantName variant -> plain(load.variantHover(variant));
            case Site.FieldName field -> plain(load.fieldHover(field));
            case Site.LocalName local -> plain(HoverText.local(local, load.written(local)));
            case Site.IncludePath include -> plain(HoverText.include(include.edge()));
            case Site.BuiltInUnit unit -> plain(HoverText.builtInUnit(unit));
            case Site.Wildcard _ -> plain("matches anything and binds nothing");
            case Site.SymbolUse use -> symbol(load, use);
            case Site.DirectiveWord word -> plain(HoverText.directive(word.directive(), load.load().evaluator()
                    .get(XiniModelQueries.SCRIPT_MODE, new FileKey(load.load().key(), word.file())).effective()
                    .keyword()));
            case Site.OverrideWord word -> override(load, word);
            case Site.AllowAttribute attribute -> plain(HoverText.allow(attribute.lints()));
        };
    }

    /**
     * Describes a symbol where it is read, with the documentation of the directive that defines it.
     *
     * <p>While the load may hold a secret that nothing marks, such as below a misspelled {@code secret}, neither a
     * value nor the documentation, which may repeat one, is shown.
     *
     * @param load the load of the request
     * @param use the site of the symbol
     * @return the contents
     */
    @Nullable
    private static Markup symbol(@NotNull final NavigationLoad load, @NotNull final Site.SymbolUse use) {
        final boolean possible = load.mayHoldSecret();
        String hidden = null;
        final String value = use.value();
        if ((value != null || use.state() == Site.SymbolState.HOST) && load.secretTexts()
                .hidesSymbol(use.name(), value == null ? "" : value, load.cancellation())) {
            hidden = "a secret key uses it";
        } else if (value != null && possible) {
            hidden = "it may be a secret";
        }
        final Span define = use.define();
        if (define == null) {
            return plain(HoverText.symbol(use, hidden, null));
        }
        final String text = HoverText.symbol(use, hidden, load.line(use.file(), define));
        return possible ? plain(text)
                : new DocView(load).declaration(text, use.file(), define, hidden != null);
    }

    /**
     * Describes what a word {@code override} overrides.
     *
     * @param load the load of the request
     * @param word the site of the word
     * @return the contents
     */
    @Nullable
    private static Markup override(@NotNull final NavigationLoad load, @NotNull final Site.OverrideWord word) {
        if (word.what() == Site.Overriding.CHECK) {
            return plain("a check cannot be overridden");
        }
        final NavigationLoad.Overridden found = load.overridden(word);
        return plain(found == null ? "overrides nothing"
                : HoverText.override(found.path(), found.file(), load.line(found.file(), found.name())));
    }

    /**
     * Wraps a plain text.
     *
     * @param text the text, or {@code null}
     * @return the contents, or {@code null} without a text
     */
    @Nullable
    private static Markup plain(@Nullable final String text) {
        return text == null ? null : Markup.plaintext(text);
    }

    /**
     * Wraps a text of the standard library.
     *
     * @param text the Markdown, or {@code null}
     * @return the contents, or {@code null} without a text
     */
    @Nullable
    private static Markup markdown(@Nullable final String text) {
        return text == null ? null : Markup.markdown(text);
    }

    /**
     * Describes a section.
     *
     * @param docs the documentation of the load
     * @param section the declaration of the section
     * @return the contents
     */
    @Nullable
    private static Markup section(@NotNull final DocView docs, @NotNull final SectionDeclaration section) {
        return docs.declaration(HoverText.section(section), section.resource(), section.pathSpan(), true);
    }

    /**
     * Describes a script item.
     *
     * @param load the load of the request
     * @param item the item
     * @return the contents, or {@code null} when its declaration is not found
     */
    @Nullable
    private static Markup item(@NotNull final NavigationLoad load, @NotNull final XiniSymbol.Item item) {
        final ScriptItems.Declaration declaration = load.declaration(item);
        return new DocView(load).item(load.itemHover(item), item.file(),
                declaration == null ? null : declaration.nameSpan());
    }

    /**
     * Describes a symbol that a {@code #define} directive defines.
     *
     * @param load the load of the request
     * @param name the site of the symbol
     * @return the contents, or {@code null} when the line of the directive is not known
     */
    @Nullable
    private static Markup symbol(@NotNull final NavigationLoad load, @NotNull final Site.HeaderName name) {
        final Integer line = load.line(name.file(), name.span());
        return line == null ? null : new DocView(load).declaration(
                HoverText.item("symbol", name.name(), null, name.file(), line), name.file(), name.span(), false);
    }

    /**
     * Describes the function or check that a section declares.
     *
     * @param load the navigation load
     * @param call the site of the name
     * @return the contents, or {@code null} for a call that the checker does not resolve
     */
    @Nullable
    private static Markup call(@NotNull final NavigationLoad load, @NotNull final Site.CallName call) {
        if (!call.declaration()) {
            return null;
        }
        if (call.key() == null) {
            final Integer line = load.line(call.file(), call.span());
            return line == null ? null : new DocView(load).declaration(
                    HoverText.item("check", load.written(call), null, call.file(), line), call.file(), call.span(),
                    false);
        }
        return function(load, call.key(), call);
    }

    /**
     * Builds the hover text of a key that a script reads or assigns: the hover of the declaration that wins, or
     * the key's path when no declaration defines it.
     *
     * @param load the load of the request
     * @param target the key the script names
     * @return the contents, or {@code null} when the winning declaration's file is not parsed
     */
    @Nullable
    private static Markup read(@NotNull final NavigationLoad load, @NotNull final ConfigurationTarget.Key target) {
        final List<Declaration> targets = load.readTargets(target);
        if (!targets.isEmpty()) {
            return key(load, targets.getFirst());
        }
        final Site function = load.function(target);
        return function == null ? Markup.plaintext("key " + target.path())
                : function(load, target.path(), function);
    }

    /**
     * Describes the function that a section declares.
     *
     * @param load the load of the request
     * @param path the path of the function
     * @param function the site of its name
     * @return the contents, or {@code null} when the function has no signature
     */
    @Nullable
    private static Markup function(@NotNull final NavigationLoad load, @NotNull final XiniPath path,
                                   @NotNull final Site function) {
        final boolean secret = load.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(load.load().key(), function.file()), path)).secret();
        return new DocView(load).declaration(load.functionHover(path, function), function.file(), function.span(),
                secret);
    }

    /**
     * Builds the hover text of a key declaration.
     *
     * @param load the load of the request
     * @param declaration the declaration under the caret
     * @return the contents, or {@code null} when the declaration's file is not parsed
     */
    @Nullable
    private static Markup key(@NotNull final NavigationLoad load, @NotNull final Declaration declaration) {
        final SiteIndex index = load.index(declaration.resource());
        final XiniDocument document = index.document();
        if (document == null) {
            return null;
        }
        final DeclaredType declared = QuantitySites.declaredType(load.load(), declaration);
        final XiniType quantity = declared.quantity() == null ? null : declared.type();
        final KeyFacts facts = load.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(load.load().key(), declaration.resource()), declaration.path()));
        final String text = HoverText.key(declaration, document.text(), document.level(), index.secrets(),
                load.lower(declaration), quantity, facts.secret());
        return new DocView(load).key(text, declaration, facts.secret(), facts.deprecated());
    }
}
