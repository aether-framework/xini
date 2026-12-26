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
import de.splatgames.aether.nodes.ide.navigation.DefinitionProvider;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Goes from a key, section or include under the caret to what it names.
 *
 * <p>A key name goes to the occurrence it overrides, the next lower one of its chain, and has none when it is the
 * lowest; a section path goes to the other headers of the same path; an include path goes to the start of the file it
 * entered; a quantity type's name and a unit go to their declaration. A built-in function, method, constant,
 * constructor or type goes to its declaration in the standard library, also from a text of the library itself, and a
 * built-in unit to the type it belongs to. A symbol goes to the {@code #define} in force, {@code override} to what it
 * overrides, a module in an annotation to the name in its header. Values and refused includes have none. Only the load
 * of the requesting document and the library are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniDefinition implements DefinitionProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniDefinition INSTANCE = new XiniDefinition();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniDefinition() {
    }

    /**
     * Returns the definition targets at a caret offset of the context's document.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the targets in descending relevance, empty when no site is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<NavigationTarget> definition(@NotNull final FeatureContext context,
                                             @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        Objects.requireNonNull(context, "context");
        final LibrarySites sites = LibrarySites.of(context);
        if (sites != null) {
            return sites.definition(context, offset);
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return List.of();
            }
            final Site site = load.meantAt(offset);
            if (site == null) {
                return List.of();
            }
            return targets(context, load, site);
        }
    }

    /**
     * Returns what a site leads to.
     *
     * @param context active feature context
     * @param load the load of the request
     * @param site a site of a file of the load
     * @return the targets in descending relevance, empty when the site names nothing with a place
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    static List<NavigationTarget> targets(@NotNull final FeatureContext context, @NotNull final NavigationLoad load,
                                          @NotNull final Site site) {
        final List<FileRange> targets = new ArrayList<>();
        NavigationTarget library = null;
        switch (site) {
            case Site.KeyName name -> {
                final List<Declaration> lower = load.lower(name.declaration());
                if (!lower.isEmpty()) {
                    final Declaration overridden = lower.getFirst();
                    targets.add(load.name(overridden.resource(), overridden.keySpan()));
                }
            }
            case Site.SectionName name -> {
                for (final SectionDeclaration other : load.sections(name.section().path())) {
                    if (!other.resource().equals(name.section().resource())
                            || other.ordinal() != name.section().ordinal()) {
                        targets.add(load.name(other.resource(), other.pathSpan()));
                    }
                }
            }
            case Site.IncludePath include -> {
                final IncludeEdgeInfo edge = include.edge();
                if (edge.target() != null && edge.isLoaded()) {
                    targets.add(load.start(edge.target()));
                }
            }
            case Site.KeyRead read -> keys(load, read.target(), targets);
            case Site.KeyWrite write -> keys(load, write.target(), targets);
            case Site.SectionRead read -> {
                final List<SectionDeclaration> sections = load.sections(read.target().path());
                if (!sections.isEmpty()) {
                    targets.add(load.name(sections.getFirst().resource(), sections.getFirst().pathSpan()));
                }
            }
            case Site.ItemUse use -> {
                final ScriptItems.Declaration declaration = load.declaration(use.item());
                if (declaration != null) {
                    targets.add(load.name(use.item().file(), declaration.nameSpan()));
                }
            }
            case Site.ItemName _ -> {
                // The name is the definition.
            }
            case Site.KeyValue _ -> {
                // A written value names nothing.
            }
            case Site.QuantityName name -> {
                if (!name.isDeclaration()) {
                    targets.add(load.name(name.declaration().resource(), name.declaration().nameSpan()));
                }
            }
            case Site.UnitName unit -> {
                if (!unit.isDeclaration()) {
                    targets.add(load.name(unit.declaration().resource(), unit.unit().nameSpan()));
                }
            }
            case Site.BuiltInUnit unit -> {
                final BuiltinDeclaration type =
                        BuiltinSignatures.standard().typeDeclaration(unit.type().name());
                library = type == null ? null : NavigationLoad.library(context, type);
            }
            case Site.BuiltInName name -> library = NavigationLoad.library(context, name.declaration());
            case Site.BuiltInType type -> library = NavigationLoad.library(context, type.declaration());
            case Site.FieldName _, Site.MethodName _, Site.VariantName _, Site.LocalName _ -> {
                final Site declaration = load.declared(site);
                if (declaration != null && !declaration.span().equals(site.span())) {
                    targets.add(load.load().locate(declaration.span()));
                }
            }
            case Site.ModulePart part -> {
                if (part.target() != null) {
                    targets.add(part.annotation() ? load.module(part.target()) : load.start(part.target()));
                }
            }
            case Site.SymbolUse use -> {
                if (use.define() != null) {
                    targets.add(load.load().locate(use.define()));
                }
            }
            case Site.OverrideWord word -> {
                final NavigationLoad.Overridden overridden = load.overridden(word);
                if (overridden != null) {
                    targets.add(load.name(overridden.file(), overridden.name()));
                }
            }
            case Site.HeaderName name -> {
                // the module name of a part leads to the door of its module; any other header name is its own
                // definition
                if (name.module() && load.load().isThroughDoor()) {
                    targets.add(load.module(load.load().key().root()));
                }
            }
            case Site.CallName _, Site.Wildcard _ -> {
                // The name of a section function or check is the definition; a wildcard names nothing.
            }
            case Site.DirectiveWord _, Site.AllowAttribute _ -> {
                // The standard library declares neither directives nor attributes.
            }
        }
        final List<NavigationTarget> result = new ArrayList<>();
        if (library != null) {
            result.add(library);
        }
        for (final FileRange target : targets) {
            if (target != null) {
                result.add(NavigationTarget.of(target.file(), target.range()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Adds the declarations of a key that a script reads or assigns.
     *
     * @param load the load of the request
     * @param target the key the script names
     * @param targets the targets so far
     */
    private static void keys(@NotNull final NavigationLoad load, @NotNull final ConfigurationTarget.Key target,
                             @NotNull final List<FileRange> targets) {
        for (final Declaration occurrence : load.readTargets(target)) {
            targets.add(load.name(occurrence.resource(), occurrence.keySpan()));
        }
        final Site function = targets.isEmpty() ? load.function(target) : null;
        if (function != null) {
            targets.add(load.load().locate(function.span()));
        }
    }
}
