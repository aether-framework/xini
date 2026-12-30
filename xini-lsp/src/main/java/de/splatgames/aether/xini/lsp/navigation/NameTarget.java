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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.ModuleDoors;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What a site names, independent of the load that found it: two sites of any loads name the same thing exactly when
 * their targets are equal.
 *
 * <p>Keys and sections are named by their path. Everything a script declares is named by its declaring file and its
 * name, an alias and a local by the place that introduces them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
sealed interface NameTarget {

    /**
     * Returns what a site names.
     *
     * @param load the load of the site
     * @param site a site, or {@code null}
     * @return what the site names, or {@code null} for a site that names nothing that can be searched
     */
    @Nullable
    static NameTarget of(@NotNull final NavigationLoad load, @Nullable final Site site) {
        return switch (site) {
            case Site.KeyName name -> declared(name.declaration());
            // a written value is data: it names nothing, also not the key it stands behind
            case Site.KeyValue _ -> null;
            case Site.KeyRead read -> key(load, read.target(), site.file());
            case Site.KeyWrite write -> key(load, write.target(), site.file());
            case Site.CallName call -> call.key() == null ? null : declared(false, call.key(), call.file());
            case Site.SectionName name -> declared(true, name.section().path(), name.section().resource());
            case Site.SectionRead read -> {
                final Set<ResourceId> files = new LinkedHashSet<>();
                for (final SectionDeclaration section : load.sections(read.target().path())) {
                    files.add(section.resource());
                }
                final ResourceId file = read.definingFile();
                yield file == null ? new PathTarget(true, read.target().path(), true, Set.copyOf(files), true, false)
                        : new PathTarget(true, read.target().path(), files.equals(Set.of(file)), Set.of(file), false,
                                false);
            }
            case null -> null;
            default -> nominal(site);
        };
    }

    /**
     * Returns the target of a key or section that a file declares.
     *
     * @param section whether the path names a section
     * @param path the path
     * @param file the declaring file
     * @return the plain references of the path, the references of the file's own value, and every declaration
     */
    @NotNull
    private static PathTarget declared(final boolean section, @NotNull final XiniPath path,
                                       @NotNull final ResourceId file) {
        return new PathTarget(section, path, true, Set.of(file), true, false);
    }

    /**
     * Returns the target of a key that a file declares. A {@code local} key is the key of its own file alone: a key
     * of the same name in another file is another key, and so is the local key of another file.
     *
     * @param declaration the declaration under the caret
     * @return the target
     */
    @NotNull
    private static PathTarget declared(@NotNull final Declaration declaration) {
        return declaration.effectiveModifiers().contains(XiniModifier.LOCAL)
                ? new PathTarget(false, declaration.path(), true, Set.of(declaration.resource()), false, true)
                : declared(false, declaration.path(), declaration.resource());
    }

    /**
     * Returns the target of a key that a script reads or assigns.
     *
     * <p>A plain path names the value that wins, so it also covers the paths qualified with the winning file. A path
     * qualified with another file names that file's value alone.
     *
     * @param load the requesting document's load
     * @param key the key the script names
     * @param site the file of the script; a key that only it declares {@code local} is that local key
     * @return the target
     */
    @NotNull
    private static PathTarget key(@NotNull final NavigationLoad load, @NotNull final ConfigurationTarget.Key key,
                                  @NotNull final ResourceId site) {
        final List<Declaration> occurrences = load.occurrences(key.path());
        if (occurrences.isEmpty() && (key.definingFile() == null || key.definingFile().equals(site))) {
            for (final Declaration local : load.locals(key.path())) {
                if (local.resource().equals(site)) {
                    return new PathTarget(false, key.path(), true, Set.of(site), false, true);
                }
            }
        }
        final Set<ResourceId> winner = occurrences.isEmpty() ? Set.of() : Set.of(occurrences.getLast().resource());
        final ResourceId file = key.definingFile();
        return file == null ? new PathTarget(false, key.path(), true, winner, true, false)
                : new PathTarget(false, key.path(), winner.contains(file), Set.of(file), false, false);
    }

    /**
     * Returns the identity of the item, alias, quantity type or unit that a site names; two sites name the same thing
     * exactly when the results are equal.
     *
     * @param site a site
     * @return the identity, or {@code null} for a site that names a key, a section or nothing of its own
     */
    @Nullable
    static NameTarget nominal(@NotNull final Site site) {
        return switch (site) {
            case Site.ItemUse use -> use.alias() == null ? new ItemTarget(use.item())
                    : new AliasTarget(use.file(), use.alias().range());
            case Site.ItemName name -> new ItemTarget(name.item());
            case Site.QuantityName name -> name.alias() != null ? new AliasTarget(name.file(), name.alias().range())
                    : new QuantityTarget(name.declaration().resource(), name.declaration().name());
            case Site.FieldName field -> new FieldTarget(field.owner(), field.variant(), field.name());
            case Site.MethodName method -> new MethodTarget(method.owner(), method.name());
            case Site.VariantName variant -> new VariantTarget(variant.item(), variant.name());
            case Site.LocalName local -> new LocalTarget(local.file(), local.binding());
            case Site.UnitName unit -> new UnitTarget(unit.declaration().resource(), unit.declaration().name(),
                    unit.unit().name());
            default -> null;
        };
    }

    /**
     * Finds the files that declare a target, as the requesting load sees them.
     *
     * @param own the load of the requesting document
     * @param target the target
     * @param fallback the file of the site under the caret, used when no declaration is found
     * @return the declaring files, never empty
     */
    @NotNull
    static Set<ResourceId> declaringFiles(@NotNull final NavigationLoad own, @NotNull final NameTarget target,
                                                  @NotNull final ResourceId fallback) {
        final Set<ResourceId> homes = new LinkedHashSet<>();
        switch (target) {
            case final PathTarget path when !path.every() -> homes.addAll(path.files());
            case final PathTarget path when path.section() -> {
                for (final SectionDeclaration declaration : own.sections(path.path())) {
                    homes.add(declaration.resource());
                }
            }
            case final PathTarget path -> {
                for (final Declaration declaration : own.occurrences(path.path())) {
                    homes.add(declaration.resource());
                }
            }
            // the files of a segment are found by their places
            case SegmentTarget _ -> homes.add(fallback);
            case final ModuleTarget module -> {
                homes.add(module.resource());
                homes.addAll(ModuleDoors.siblings(own.load(), module.resource()));
            }
            default -> homes.add(Objects.requireNonNull(home(target), "home"));
        }
        if (homes.isEmpty()) {
            homes.add(fallback);
        }
        return homes;
    }

    /**
     * Returns the file that declares what a script or a unit names.
     *
     * @param target the target
     * @return the file, or {@code null} for a key or section, which several files can declare
     */
    @Nullable
    static ResourceId home(@NotNull final NameTarget target) {
        return switch (target) {
            case final AliasTarget alias -> alias.resource();
            case final ItemTarget item -> item.item().file();
            case final QuantityTarget quantity -> quantity.resource();
            case final UnitTarget unit -> unit.resource();
            case final FieldTarget field -> field.owner().file();
            case final MethodTarget method -> method.owner().file();
            case final VariantTarget variant -> variant.owner().file();
            case final LocalTarget local -> local.resource();
            case final SegmentTarget segment -> segment.local();
            case final SymbolTarget symbol -> symbol.resource();
            case final ModuleTarget module -> module.resource();
            case PathTarget _ -> null;
        };
    }

    /**
     * Returns the file that no use of a target can leave in a load.
     *
     * <p>Beside a target that never leaves its file this is the file of an item or quantity type without {@code pub}:
     * no other file can name it. Its fields, variants, methods and units can still be used elsewhere, through a key.
     * The other files of a module see its items without {@code pub}, so a file whose load holds a sibling is left by
     * them too.
     *
     * @param load a load that reads the declaring file
     * @param target the target
     * @return the file, or {@code null} when other files can use the name
     */
    @Nullable
    static ResourceId onlyFile(@NotNull final NavigationLoad load, @NotNull final NameTarget target) {
        final boolean hidden = switch (target) {
            case final ItemTarget item -> load.isPrivate(item.item());
            case final QuantityTarget quantity -> {
                final QuantityDeclaration declaration = quantity.find(load);
                yield declaration != null && !declaration.isPublic()
                        && load.isModuleKnown(quantity.resource());
            }
            default -> false;
        };
        return hidden && ModuleDoors.siblings(load.load(), Objects.requireNonNull(home(target), "home")).isEmpty()
                ? home(target) : target.onlyFile();
    }

    /**
     * Returns the file that a target cannot leave.
     *
     * @return the file of an alias, a local, a symbol or a {@code local} key, or {@code null} when other files
     *         can use the name
     */
    @Nullable
    default ResourceId onlyFile() {
        return switch (this) {
            case final AliasTarget alias -> alias.resource();
            case final LocalTarget local -> local.resource();
            case final SymbolTarget symbol -> symbol.resource();
            case final PathTarget path when path.local() -> path.files().iterator().next();
            default -> null;
        };
    }

    /**
     * A script item: a function, constant, struct, enum, alias of a type or item of the application.
     *
     * @param item the item
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record ItemTarget(@NotNull XiniSymbol.Item item) implements NameTarget {
    }

    /**
     * The key or section whose references are searched.
     *
     * @param section whether the path names a section
     * @param path the path
     * @param plain whether paths without a module are references
     * @param files the files whose qualified paths are references
     * @param every whether the declarations of every file are listed, not only those of {@code files}
     * @param local whether the target is the {@code local} key of one file, which only that file's declaration names
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record PathTarget(boolean section, @NotNull XiniPath path, boolean plain,
                              @NotNull @Unmodifiable Set<ResourceId> files, boolean every,
                              boolean local) implements NameTarget {

        /**
         * Reports whether a path in a script is a reference.
         *
         * @param ofSection whether the script path names a section
         * @param written the path
         * @param definingFile the file a qualified path names, or {@code null} for a plain one
         * @return whether it names the target
         */
        boolean covers(final boolean ofSection, @NotNull final XiniPath written,
                       @Nullable final ResourceId definingFile) {
            return this.section == ofSection && this.path.equals(written)
                    && (definingFile == null ? this.plain : this.files.contains(definingFile));
        }

        /**
         * Reports whether the declarations of a file belong to the target.
         *
         * @param file a declaring file
         * @return whether they are listed
         */
        boolean lists(@NotNull final ResourceId file) {
            return this.every || this.files.contains(file);
        }
    }

    /**
     * One segment of the paths of keys, sections and functions of sections: the last one of a common start.
     *
     * <p>Everything below the start changes with it, so {@code server} stands for the section and for every key,
     * function and section in it.
     *
     * @param path the start of the paths, whose last segment is the name
     * @param local the file of a key that is {@code local}, or {@code null} for a path that files share
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record SegmentTarget(@NotNull XiniPath path, @Nullable ResourceId local) implements NameTarget {
    }

    /**
     * A symbol of the preprocessor. No symbol leaves the file whose {@code #define} names it.
     *
     * @param resource the file
     * @param name the name with its dots
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record SymbolTarget(@NotNull ResourceId resource, @NotNull String name) implements NameTarget {
    }

    /**
     * An alias that a {@code use} item introduces.
     *
     * @param resource the file of the {@code use} item
     * @param name the span of the alias in it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record AliasTarget(@NotNull ResourceId resource, @NotNull TextRange name) implements NameTarget {
    }

    /**
     * A quantity type by its nominal identity: the declaring file and the type's name.
     *
     * @param resource the declaring file
     * @param name the type's normalized name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record QuantityTarget(@NotNull ResourceId resource, @NotNull String name) implements NameTarget {

        /**
         * Finds the declaration in a load.
         *
         * @param load a searched load
         * @return the declaration, or {@code null} when the load does not declare it
         */
        @Nullable
        QuantityDeclaration find(@NotNull final NavigationLoad load) {
            return QuantitySites.declared(load.load(), this.resource, this.name);
        }
    }

    /**
     * A unit by its nominal identity: the declaring file, the quantity type's name and the unit's name.
     *
     * @param resource the declaring file
     * @param quantity the quantity type's normalized name
     * @param unit the case-exact unit name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record UnitTarget(@NotNull ResourceId resource, @NotNull String quantity, @NotNull String unit)
            implements NameTarget {
    }

    /**
     * A field of a struct or of an enum variant as the thing being searched.
     *
     * @param owner the struct or enum
     * @param variant the name of the variant, or {@code null} for a struct
     * @param name the name of the field
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record FieldTarget(@NotNull XiniSymbol.Item owner, @Nullable String variant, @NotNull String name)
            implements NameTarget {
    }

    /**
     * A method or associated function as the thing being searched.
     *
     * @param owner the struct or enum
     * @param name the name of the method
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record MethodTarget(@NotNull XiniSymbol.Item owner, @NotNull String name) implements NameTarget {
    }

    /**
     * An enum variant as the thing being searched.
     *
     * @param owner the enum
     * @param name the name of the variant
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record VariantTarget(@NotNull XiniSymbol.Item owner, @NotNull String name) implements NameTarget {
    }

    /**
     * A parameter or local variable as the thing being searched.
     *
     * @param resource the file whose script binds the local
     * @param binding the start offset of the first name that binds it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record LocalTarget(@NotNull ResourceId resource, int binding) implements NameTarget {
    }

    /**
     * The name of a module, which every file of the module declares.
     *
     * @param resource a file of the module that declares the name
     * @param name the name of the module
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record ModuleTarget(@NotNull ResourceId resource, @NotNull String name) implements NameTarget {
    }
}
