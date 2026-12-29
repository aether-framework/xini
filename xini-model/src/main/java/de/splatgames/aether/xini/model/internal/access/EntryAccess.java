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
package de.splatgames.aether.xini.model.internal.access;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Gives the model implementation the construction and the walk facts of entries, which the public API does not show.
 *
 * <p>The package {@code entry} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link FileEntries} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
public final class EntryAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private EntryAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link FileEntries} is accepted, and only once. FileEntries
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep FileEntries from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(FileEntries.class.getPackageName())) {
            throw new IllegalArgumentException("only FileEntries registers this access");
        }
        if (EntryAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        EntryAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     * @throws IllegalStateException if the public type has registered no implementation, which happens only while
     *         its own initialization is still running on this thread
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = EntryAccess.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(FileEntries.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = EntryAccess.calls;
        if (initialized == null) {
            throw new IllegalStateException("FileEntries registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Builds the entries of a completed or truncated walk.
     *
     * @param file queried file
     * @param declarations declarations in document order
     * @param sections usable section headers in document order
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @return new immutable entries
     * @throws NullPointerException if an argument, declaration, section or termination is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending or steps are negative
     */
    @NotNull
    public static FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
            @NotNull final List<SectionDeclaration> sections, final long steps,
            @NotNull final FileEntries.WalkTermination termination) {
        return calls().entries(file, declarations, sections, steps, termination);
    }

    /**
     * Builds the entries and the source-mask facts of a completed or truncated walk.
     *
     * @param file queried file
     * @param declarations declarations in document order
     * @param sections usable section headers in document order
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @param maskedRanges ascending, disjoint, non-adjacent value positions to mask
     * @param maskedRangesComplete whether every secret value position is represented
     * @return new immutable entries
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if ordinals are not strictly ascending, steps are negative, or ranges overlap
     */
    @NotNull
    public static FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
            @NotNull final List<SectionDeclaration> sections, final long steps,
            @NotNull final FileEntries.WalkTermination termination, @NotNull final List<Span> maskedRanges,
            final boolean maskedRangesComplete) {
        return calls().entries(file, declarations, sections, steps, termination, maskedRanges, maskedRangesComplete);
    }

    /**
     * Builds all facts of a walk, including the deferred composites.
     *
     * @param file queried file
     * @param declarations active declarations in document order
     * @param sections active usable section headers in document order
     * @param inactive inactive declarations in document order
     * @param conditional active declaration ordinals that stand in branch bodies
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @param maskedRanges ascending, disjoint, non-adjacent value positions to mask
     * @param maskedRangesComplete whether every secret value position is represented
     * @param symbolReferences defined symbol references keyed by active declaration ordinal
     * @param deferredComposites rejected composites retained for the declaration chain only
     * @return new immutable entries
     * @throws NullPointerException if an argument, element, key or value is {@code null}
     * @throws IllegalArgumentException if ordinals, steps, metadata or ranges are not consistent
     */
    @NotNull
    public static FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
            @NotNull final List<SectionDeclaration> sections, @NotNull final List<Declaration> inactive,
            @NotNull final BitSet conditional, final long steps, @NotNull final FileEntries.WalkTermination termination,
            @NotNull final List<Span> maskedRanges, final boolean maskedRangesComplete,
            @NotNull final Map<Integer, SymbolReference> symbolReferences,
            @NotNull final List<FileEntries.DeferredComposite> deferredComposites) {
        return calls().entries(file, declarations, sections, inactive, conditional, steps, termination, maskedRanges,
                maskedRangesComplete, symbolReferences, deferredComposites);
    }

    /**
     * Returns the declarations of a path that the declaration chain sees.
     *
     * @param entries entries to ask
     * @param path absolute path
     * @return the declarations of the chain at that path, in document order
     */
    @NotNull
    public static List<Declaration> chainFind(@NotNull final FileEntries entries, @NotNull final XiniPath path) {
        return calls().chainFind(entries, path);
    }

    /**
     * Returns the composites of a path that wait for the declared-type pass.
     *
     * @param entries entries to ask
     * @param path absolute path
     * @return the deferred composites at that path, in document order
     */
    @NotNull
    public static List<FileEntries.DeferredComposite> deferredFind(@NotNull final FileEntries entries,
            @NotNull final XiniPath path) {
        return calls().deferredFind(entries, path);
    }

    /**
     * Reports whether the walk of the entries ended at its step limit.
     *
     * @param entries entries to ask
     * @return whether the step limit ended the walk
     */
    public static boolean stoppedByStepLimit(@NotNull final FileEntries entries) {
        return calls().stoppedByStepLimit(entries);
    }

    /**
     * Creates the result of a path without a type declaration.
     *
     * @param path path of the key
     * @return a new undeclared result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static DeclaredType undeclared(@NotNull final XiniPath path) {
        return calls().undeclared(path);
    }

    /**
     * Creates the result of a path with one agreeing type declaration.
     *
     * @param path path of the key
     * @param type declared type
     * @param quantity quantity declaration of the type, or {@code null}
     * @param site the declaration that decides
     * @param dissenting declarations that disagree with the site
     * @return a new declared result
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static DeclaredType declared(@NotNull final XiniPath path, @NotNull final XiniType type,
            @Nullable final QuantityDeclaration quantity, @NotNull final Declaration site,
            @NotNull final List<Declaration> dissenting) {
        return calls().declared(path, type, quantity, site, dissenting);
    }

    /**
     * Creates the result of a path whose type declarations conflict.
     *
     * @param path path of the key
     * @param site the declaration that is reported
     * @param dissenting declarations that disagree with the site
     * @return a new invalid result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DeclaredType invalid(@NotNull final XiniPath path, @NotNull final Declaration site,
            @NotNull final List<Declaration> dissenting) {
        return calls().invalid(path, site, dissenting);
    }

    /**
     * Reports whether a declaration is one of the dissenting declarations of a result.
     *
     * @param type result to ask
     * @param declaration declaration to look up
     * @return whether the declaration disagrees with the deciding one
     */
    public static boolean isDissenting(@NotNull final DeclaredType type, @NotNull final Declaration declaration) {
        return calls().isDissenting(type, declaration);
    }

    /**
     * Creates the provenance of one occurrence of a key.
     *
     * @param declaration the occurrence
     * @param origin its origin
     * @param occurrence zero-based occurrence index
     * @param winner whether this occurrence decides the value
     * @return a new provenance
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static KeyProvenance provenance(@NotNull final Declaration declaration, @NotNull final XiniOrigin origin,
            final int occurrence, final boolean winner) {
        return calls().provenance(declaration, origin, occurrence, winner);
    }

    /**
     * Creates a resolved entry with its declared type and modifiers.
     *
     * @param path path of the key
     * @param provenance occurrences in load order
     * @param declaredType declared type, or {@code null}
     * @param modifiers effective modifiers
     * @return a new resolved entry
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the occurrences are inconsistent
     */
    @NotNull
    public static ResolvedEntry resolved(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance,
            @Nullable final XiniType declaredType, @NotNull final ModifierSet modifiers) {
        return calls().resolved(path, provenance, declaredType, modifiers);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
        /**
         * Builds the entries of a completed or truncated walk.
         *
         * @param file queried file
         * @param declarations declarations in document order
         * @param sections usable section headers in document order
         * @param steps charged walk steps
         * @param termination the reason that entries are absent, when any
         * @return new immutable entries
         * @throws NullPointerException if an argument, declaration, section or termination is {@code null}
         * @throws IllegalArgumentException if declaration ordinals are not strictly ascending or steps are negative
         */
        @NotNull
        FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, final long steps,
                @NotNull final FileEntries.WalkTermination termination);

        /**
         * Builds the entries and the source-mask facts of a completed or truncated walk.
         *
         * @param file queried file
         * @param declarations declarations in document order
         * @param sections usable section headers in document order
         * @param steps charged walk steps
         * @param termination the reason that entries are absent, when any
         * @param maskedRanges ascending, disjoint, non-adjacent value positions to mask
         * @param maskedRangesComplete whether every secret value position is represented
         * @return new immutable entries
         * @throws NullPointerException if an argument or list element is {@code null}
         * @throws IllegalArgumentException if ordinals are not strictly ascending, steps are negative, or ranges
         *         overlap
         */
        @NotNull
        FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, final long steps,
                @NotNull final FileEntries.WalkTermination termination, @NotNull final List<Span> maskedRanges,
                final boolean maskedRangesComplete);

        /**
         * Builds all facts of a walk, including the deferred composites.
         *
         * @param file queried file
         * @param declarations active declarations in document order
         * @param sections active usable section headers in document order
         * @param inactive inactive declarations in document order
         * @param conditional active declaration ordinals that stand in branch bodies
         * @param steps charged walk steps
         * @param termination the reason that entries are absent, when any
         * @param maskedRanges ascending, disjoint, non-adjacent value positions to mask
         * @param maskedRangesComplete whether every secret value position is represented
         * @param symbolReferences defined symbol references keyed by active declaration ordinal
         * @param deferredComposites rejected composites retained for the declaration chain only
         * @return new immutable entries
         * @throws NullPointerException if an argument, element, key or value is {@code null}
         * @throws IllegalArgumentException if ordinals, steps, metadata or ranges are not consistent
         */
        @NotNull
        FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, @NotNull final List<Declaration> inactive,
                @NotNull final BitSet conditional, final long steps,
                @NotNull final FileEntries.WalkTermination termination, @NotNull final List<Span> maskedRanges,
                final boolean maskedRangesComplete, @NotNull final Map<Integer, SymbolReference> symbolReferences,
                @NotNull final List<FileEntries.DeferredComposite> deferredComposites);

        /**
         * Returns the declarations of a path that the declaration chain sees.
         *
         * @param entries entries to ask
         * @param path absolute path
         * @return the declarations of the chain at that path, in document order
         */
        @NotNull
        List<Declaration> chainFind(@NotNull final FileEntries entries, @NotNull final XiniPath path);

        /**
         * Returns the composites of a path that wait for the declared-type pass.
         *
         * @param entries entries to ask
         * @param path absolute path
         * @return the deferred composites at that path, in document order
         */
        @NotNull
        List<FileEntries.DeferredComposite> deferredFind(@NotNull final FileEntries entries,
                @NotNull final XiniPath path);

        /**
         * Reports whether the walk of the entries ended at its step limit.
         *
         * @param entries entries to ask
         * @return whether the step limit ended the walk
         */
        boolean stoppedByStepLimit(@NotNull final FileEntries entries);

        /**
         * Creates the result of a path without a type declaration.
         *
         * @param path path of the key
         * @return a new undeclared result
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @NotNull
        DeclaredType undeclared(@NotNull final XiniPath path);

        /**
         * Creates the result of a path with one agreeing type declaration.
         *
         * @param path path of the key
         * @param type declared type
         * @param quantity quantity declaration of the type, or {@code null}
         * @param site the declaration that decides
         * @param dissenting declarations that disagree with the site
         * @return a new declared result
         * @throws NullPointerException if a required argument is {@code null}
         */
        @NotNull
        DeclaredType declared(@NotNull final XiniPath path, @NotNull final XiniType type,
                @Nullable final QuantityDeclaration quantity, @NotNull final Declaration site,
                @NotNull final List<Declaration> dissenting);

        /**
         * Creates the result of a path whose type declarations conflict.
         *
         * @param path path of the key
         * @param site the declaration that is reported
         * @param dissenting declarations that disagree with the site
         * @return a new invalid result
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        DeclaredType invalid(@NotNull final XiniPath path, @NotNull final Declaration site,
                @NotNull final List<Declaration> dissenting);

        /**
         * Reports whether a declaration is one of the dissenting declarations of a result.
         *
         * @param type result to ask
         * @param declaration declaration to look up
         * @return whether the declaration disagrees with the deciding one
         */
        boolean isDissenting(@NotNull final DeclaredType type, @NotNull final Declaration declaration);

        /**
         * Creates the provenance of one occurrence of a key.
         *
         * @param declaration the occurrence
         * @param origin its origin
         * @param occurrence zero-based occurrence index
         * @param winner whether this occurrence decides the value
         * @return a new provenance
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        KeyProvenance provenance(@NotNull final Declaration declaration, @NotNull final XiniOrigin origin,
                final int occurrence, final boolean winner);

        /**
         * Creates a resolved entry with its declared type and modifiers.
         *
         * @param path path of the key
         * @param provenance occurrences in load order
         * @param declaredType declared type, or {@code null}
         * @param modifiers effective modifiers
         * @return a new resolved entry
         * @throws NullPointerException if a required argument is {@code null}
         * @throws IllegalArgumentException if the occurrences are inconsistent
         */
        @NotNull
        ResolvedEntry resolved(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance,
                @Nullable final XiniType declaredType, @NotNull final ModifierSet modifiers);
    }
}
