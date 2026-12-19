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

import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Lists the references of the key, section, script item, quantity type or unit under the caret across the loads that
 * read its file.
 *
 * <p>A reference is a script read of a key or section, a use of a script item, or a name of a quantity type or unit
 * outside its declaration, in any file of a searched load; quantity types and units are matched by declaring file and
 * name, never by structure. A path qualified with a module refers to the value of that file, and an alias that a
 * {@code use} item introduces is a name of its own. The requesting document's load is searched first, then the loads
 * of up to {@link #MAX_ROOTS} other open documents whose source graph holds the file of the site under the caret, or
 * the declaring file of the site, so an open file that includes the document contributes its reads and overriding
 * declarations and one that does not contributes nothing. At most {@link #MAX_CANDIDATES} other documents are loaded
 * to find them. Declaration sites are listed only when the client asks for them. The result holds at most {@link
 * #MAX_REFERENCES} ranges; the host sorts them and removes duplicates. A text of
 * the standard library has none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniReferences implements ReferencesProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniReferences INSTANCE = new XiniReferences();

    /**
     * Largest number of other open documents whose loads are searched.
     */
    static final int MAX_ROOTS = 8;

    /**
     * Largest number of other open documents whose loads are opened to find the roots.
     */
    static final int MAX_CANDIDATES = 64;

    /**
     * Largest number of ranges in one result.
     */
    static final int MAX_REFERENCES = 10_000;

    /**
     * Declarations visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniReferences() {
    }

    /**
     * Returns the references of the site at a caret offset of the context's document.
     *
     * <p>The references of a key are the script reads and assignments of its path, of a section the script reads of
     * the section, and of a script item its uses; the declarations follow when asked for.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @return the ranges, empty when no key, section or item is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<FileRange> references(@NotNull final FeatureContext context,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      final boolean includeDeclaration) {
        Objects.requireNonNull(context, "context");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        try (NavigationLoad own = NavigationLoad.open(context)) {
            if (own == null) {
                return List.of();
            }
            final Site site = own.siteAt(offset);
            final Object target = target(own, site);
            if (site == null || target == null) {
                return List.of();
            }
            final Set<ResourceId> homes = declaringFiles(own, target, site.file());
            final Set<FileRange> result = new LinkedHashSet<>();
            collect(own, target, includeDeclaration, result);
            final Analysis analysis = context.analysis();
            int roots = 0;
            int candidates = 0;
            for (final FileId file : analysis.openFiles()) {
                if (roots == MAX_ROOTS || candidates == MAX_CANDIDATES || result.size() >= MAX_REFERENCES) {
                    break;
                }
                context.cancellation().checkCancelled();
                if (file.equals(context.file())) {
                    continue;
                }
                candidates++;
                try (NavigationLoad other = NavigationLoad.openOther(context, analysis.path(file))) {
                    if (other != null && reads(other, homes)) {
                        roots++;
                        collect(other, target, includeDeclaration, result);
                    }
                }
            }
            final List<FileRange> list = List.copyOf(result);
            return list.size() > MAX_REFERENCES ? list.subList(0, MAX_REFERENCES) : list;
        }
    }

    /**
     * Returns what the site under the caret names.
     *
     * @param load the requesting document's load
     * @param site a site, or {@code null}
     * @return a {@link PathTarget}, a script item, an {@link AliasTarget}, a {@link QuantityTarget} or a
     *         {@link UnitTarget}; {@code null} for any other site
     */
    @Nullable
    private static Object target(@NotNull final NavigationLoad load, @Nullable final Site site) {
        return switch (site) {
            case Site.KeyName name -> declared(name.declaration());
            case Site.KeyValue value -> declared(value.declaration());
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
     * @return a script item, an {@link AliasTarget}, a {@link QuantityTarget} or a {@link UnitTarget}; {@code null} for
     *         any other site
     */
    @Nullable
    static Object nominal(@NotNull final Site site) {
        return switch (site) {
            case Site.ItemUse use -> use.alias() == null ? use.item() : new AliasTarget(use.file(), use.alias());
            case Site.ItemName name -> name.item();
            case Site.QuantityName name -> name.alias() != null ? new AliasTarget(name.file(), name.alias())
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
     * @param own the requesting document's load
     * @param target a {@link PathTarget}, a script item, a quantity type or a unit
     * @param fallback the file of the site under the caret, used when no declaration is found
     * @return the declaring files, never empty
     */
    @NotNull
    private static Set<ResourceId> declaringFiles(@NotNull final NavigationLoad own, @NotNull final Object target,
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
            case final AliasTarget alias -> homes.add(alias.resource());
            case final XiniSymbol.Item item -> homes.add(item.file());
            case final QuantityTarget quantity -> homes.add(quantity.resource());
            case final UnitTarget unit -> homes.add(unit.resource());
            case final FieldTarget field -> homes.add(field.owner().file());
            case final MethodTarget method -> homes.add(method.owner().file());
            case final VariantTarget variant -> homes.add(variant.owner().file());
            case final LocalTarget local -> homes.add(local.resource());
            default -> {
                // no other targets are built
            }
        }
        if (homes.isEmpty()) {
            homes.add(fallback);
        }
        return homes;
    }

    /**
     * Reports whether a load read one of the declaring files.
     *
     * @param load another open document's load
     * @param homes the declaring files
     * @return whether the load's source graph holds one of them
     */
    private static boolean reads(@NotNull final NavigationLoad load, @NotNull final Set<ResourceId> homes) {
        for (final ResourceId home : homes) {
            if (load.load().graph().find(home) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds the references of a key, section or item in one load: the script sites of every file the load read that
     * name it, then its declarations when asked for.
     *
     * @param load the load to search
     * @param target a {@link PathTarget} or a script item
     * @param includeDeclaration whether declaration sites are added
     * @param result the ranges so far
     */
    private static void collect(@NotNull final NavigationLoad load, @NotNull final Object target,
                                final boolean includeDeclaration, @NotNull final Set<FileRange> result) {
        int count = 0;
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource == null || target instanceof final PathTarget path && path.local()
                    && !path.files().contains(resource)) {
                continue;
            }
            for (final Site site : load.index(resource).all()) {
                if (++count % POLL_INTERVAL == 0) {
                    load.cancellation().checkCancelled();
                }
                if (result.size() >= MAX_REFERENCES) {
                    return;
                }
                if (names(site, target, includeDeclaration)) {
                    add(result, load.load().locate(site.span()));
                }
            }
        }
        if (!includeDeclaration) {
            return;
        }
        switch (target) {
            case final PathTarget path when path.section() -> {
                for (final SectionDeclaration declaration : load.sections(path.path())) {
                    if (path.lists(declaration.resource())) {
                        add(result, load.name(declaration.resource(), declaration.pathSpan()));
                    }
                }
            }
            case final PathTarget path -> {
                final List<Declaration> keys = new ArrayList<>(path.local() ? load.locals(path.path())
                        : load.occurrences(path.path()));
                for (final Declaration declaration : keys) {
                    if (++count % POLL_INTERVAL == 0) {
                        load.cancellation().checkCancelled();
                    }
                    if (path.lists(declaration.resource())) {
                        add(result, load.name(declaration.resource(), declaration.keySpan()));
                    }
                    if (result.size() >= MAX_REFERENCES) {
                        return;
                    }
                }
            }
            case final XiniSymbol.Item item -> {
                final ScriptItems.Declaration declaration = load.declaration(item);
                if (declaration != null) {
                    add(result, load.name(item.file(), declaration.nameSpan()));
                }
            }
            case final QuantityTarget quantity -> {
                final QuantityDeclaration declaration = quantity.find(load);
                if (declaration != null) {
                    add(result, load.name(quantity.resource(), declaration.nameSpan()));
                }
            }
            case final UnitTarget unit -> {
                final QuantityDeclaration declaration = new QuantityTarget(unit.resource(), unit.quantity()).find(load);
                final QuantityDeclaration.UnitSite entry = declaration == null ? null
                        : QuantitySites.unit(declaration, unit.unit());
                if (entry != null) {
                    add(result, load.name(unit.resource(), entry.nameSpan()));
                }
            }
            default -> {
                // no other targets are built
            }
        }
    }

    /**
     * Reports whether a script site refers to a target.
     *
     * @param site a site
     * @param target a {@link PathTarget}, a script item, an {@link AliasTarget}, a quantity type or a unit
     * @param includeDeclaration whether an alias in its {@code use} item and a function of a section count
     * @return whether the site is a reference of the target
     */
    private static boolean names(@NotNull final Site site, @NotNull final Object target,
                                 final boolean includeDeclaration) {
        return switch (site) {
            case Site.KeyRead read -> target instanceof final PathTarget path
                    && path.covers(false, read.target().path(), read.target().definingFile());
            case Site.KeyWrite write -> target instanceof final PathTarget path
                    && path.covers(false, write.target().path(), write.target().definingFile());
            case Site.SectionRead read -> target instanceof final PathTarget path
                    && path.covers(true, read.target().path(), read.definingFile());
            case Site.CallName call -> includeDeclaration && target instanceof final PathTarget path
                    && !path.section() && path.path().equals(call.key()) && path.lists(call.file());
            case Site.ItemUse use -> target.equals(nominal(use))
                    && (includeDeclaration || !use.span().equals(use.alias()));
            case Site.QuantityName name -> !name.isDeclaration() && target.equals(nominal(name))
                    && (includeDeclaration || !name.span().equals(name.alias()));
            case Site.UnitName unit -> !unit.isDeclaration() && target.equals(nominal(unit));
            case Site.FieldName field -> (includeDeclaration || !field.declaration())
                    && target.equals(nominal(field));
            case Site.MethodName method -> (includeDeclaration || !method.declaration())
                    && target.equals(nominal(method));
            case Site.VariantName variant -> (includeDeclaration || !variant.declaration())
                    && target.equals(nominal(variant));
            case Site.LocalName local -> (includeDeclaration || !local.declaration())
                    && target.equals(nominal(local));
            default -> false;
        };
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
     * @since 0.1.0
     */
    private record PathTarget(boolean section, @NotNull XiniPath path, boolean plain,
                              @NotNull @Unmodifiable Set<ResourceId> files, boolean every,
                              boolean local) {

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
     * An alias that a {@code use} item introduces.
     *
     * @param resource the file of the {@code use} item
     * @param name the span of the alias in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AliasTarget(@NotNull ResourceId resource, @NotNull Span name) {
    }

    /**
     * A quantity type by its nominal identity: the declaring file and the type's name.
     *
     * @param resource the declaring file
     * @param name the type's normalized name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record QuantityTarget(@NotNull ResourceId resource, @NotNull String name) {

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
     * @since 0.1.0
     */
    private record UnitTarget(@NotNull ResourceId resource, @NotNull String quantity, @NotNull String unit) {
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
    private record FieldTarget(@NotNull XiniSymbol.Item owner, @Nullable String variant, @NotNull String name) {
    }

    /**
     * A method or associated function as the thing being searched.
     *
     * @param owner the struct or enum
     * @param name the name of the method
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record MethodTarget(@NotNull XiniSymbol.Item owner, @NotNull String name) {
    }

    /**
     * An enum variant as the thing being searched.
     *
     * @param owner the enum
     * @param name the name of the variant
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record VariantTarget(@NotNull XiniSymbol.Item owner, @NotNull String name) {
    }

    /**
     * A parameter or local variable as the thing being searched.
     *
     * @param resource the file whose script binds the local
     * @param binding the start offset of the first name that binds it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record LocalTarget(@NotNull ResourceId resource, int binding) {
    }

    /**
     * Adds a range unless it is {@code null}.
     *
     * @param result the ranges so far
     * @param range the range to add
     */
    private static void add(@NotNull final Set<FileRange> result, @Nullable final FileRange range) {
        if (range != null) {
            result.add(range);
        }
    }
}
