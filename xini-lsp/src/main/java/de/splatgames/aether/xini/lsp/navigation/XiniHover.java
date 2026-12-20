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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Describes the key, section, include, script item, quantity type or unit under the caret in plain text, and a
 * built-in name in Markdown.
 *
 * <p>A key shows its path and type, its value as written, its effective modifiers, where it is declared and the
 * occurrences it overrides; a section its path, modifiers and place; an include path the file it names or why it
 * failed; a quantity type its base type and units; a unit its factor, or in a literal the literal's count in base
 * units. A built-in function, method, constant, constructor or type shows its declaration and its documentation from
 * the standard library. A secret key shows {@code ***} as its value, and no hover starts inside a masked range. Only
 * the load of the requesting document and the library are read.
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
            final String module = site instanceof final Site.ModulePart part
                    ? NavigationLoad.libraryModuleHover(part) : null;
            final String text = module != null ? module : switch (site) {
                case Site.KeyName name -> key(load, name.declaration());
                case Site.KeyValue value -> key(load, value.declaration());
                case Site.SectionName name -> HoverText.section(name.section());
                case Site.IncludePath include -> HoverText.include(include.edge());
                case Site.KeyRead read -> read(load, read.target());
                case Site.KeyWrite write -> read(load, write.target());
                case Site.SectionRead read -> {
                    final List<SectionDeclaration> sections = load.sections(read.target().path());
                    yield sections.isEmpty() ? "section " + read.target().path()
                            : HoverText.section(sections.getFirst());
                }
                case Site.ItemUse use -> load.itemHover(use.item());
                case Site.ItemName name -> load.itemHover(name.item());
                case Site.VariantName variant -> load.variantHover(variant);
                case Site.BuiltInName name -> NavigationLoad.libraryHover(name.declaration(), name.minor());
                case Site.BuiltInType type -> NavigationLoad.libraryHover(type.declaration(), 0);
                case Site.FieldName field -> load.fieldHover(field);
                case Site.MethodName method -> load.methodHover(method);
                case Site.LocalName local -> HoverText.local(local, load.written(local));
                case Site.ModulePart part -> HoverText.module(part);
                case Site.CallName call -> call(load, call);
                case Site.Wildcard _ -> null;
                case Site.QuantityName name -> {
                    final Integer line = load.line(name.declaration().resource(), name.declaration().nameSpan());
                    yield line == null ? null : HoverText.quantity(name.declaration(), line);
                }
                case Site.UnitName unit -> HoverText.unit(unit);
                case Site.BuiltInUnit unit -> HoverText.builtInUnit(unit);
            };
            if (text == null) {
                return null;
            }
            final boolean library = module != null || site instanceof Site.BuiltInName
                    || site instanceof Site.BuiltInType;
            return new Hover(range, library ? Markup.markdown(text) : Markup.plaintext(text));
        }
    }

    /**
     * Describes the function or check that a section declares.
     *
     * @param load the navigation load
     * @param call the site of the name
     * @return the text, or {@code null} for a call that the checker does not resolve
     */
    @Nullable
    private static String call(@NotNull final NavigationLoad load, @NotNull final Site.CallName call) {
        if (!call.declaration()) {
            return null;
        }
        if (call.key() == null) {
            final Integer line = load.line(call.file(), call.span());
            return line == null ? null : HoverText.item("check", load.written(call), null, call.file(), line);
        }
        return load.functionHover(call.key(), call);
    }

    /**
     * Builds the hover text of a key that a script reads or assigns: the hover of the declaration that wins, or
     * the key's path when no declaration defines it.
     *
     * @param load the load of the request
     * @param target the key the script names
     * @return the text, or {@code null} when the winning declaration's file is not parsed
     */
    @Nullable
    private static String read(@NotNull final NavigationLoad load, @NotNull final ConfigurationTarget.Key target) {
        final List<Declaration> targets = load.readTargets(target);
        if (!targets.isEmpty()) {
            return key(load, targets.getFirst());
        }
        final Site function = load.function(target);
        return function == null ? "key " + target.path() : load.functionHover(target.path(), function);
    }

    /**
     * Builds the hover text of a key declaration.
     *
     * @param load the load of the request
     * @param declaration the declaration under the caret
     * @return the text, or {@code null} when the declaration's file is not parsed
     */
    @Nullable
    private static String key(@NotNull final NavigationLoad load, @NotNull final Declaration declaration) {
        final SiteIndex index = load.index(declaration.resource());
        final XiniDocument document = index.document();
        if (document == null) {
            return null;
        }
        final DeclaredType declared = QuantitySites.declaredType(load.load(), declaration);
        final XiniType quantity = declared.quantity() == null ? null : declared.type();
        final boolean secretFacts = load.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(load.load().key(), declaration.resource()), declaration.path())).secret();
        return HoverText.key(declaration, document.text(), document.level(), index.secrets(), load.lower(declaration),
                quantity, secretFacts);
    }
}
