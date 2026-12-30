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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.internal.access.EntryAccess;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Contains all readable declarations of one file and the work charged while finding them.
 *
 * <p>Declarations retain document order. Deferred unit composites stay available only to the package-private
 * declaration chain until conformance accepts them, so they do not appear in the public declaration list or lookup.
 * Paths retain first-declaration order, and lookup is constant time. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class FileEntries {

    static {
        EntryAccess.register(new Calls());
    }

    /**
     * Queried file.
     */
    @NotNull
    private final FileKey file;
    /**
     * Declarations in document order.
     */
    @NotNull
    private final List<Declaration> declarations;
    /**
     * Declarations visible to file-entry consumers after deferred composites are withheld.
     */
    @NotNull
    private final List<Declaration> visibleDeclarations;
    /**
     * Declarations in inactive branch bodies, kept outside all active indexes.
     */
    @NotNull
    private final List<Declaration> inactive;
    /**
     * Active declaration ordinals whose key stands in a conditional branch body.
     */
    @NotNull
    private final BitSet conditional;
    /**
     * Distinct readable paths in first-declaration order.
     */
    @NotNull
    private final List<XiniPath> paths;
    /**
     * Distinct paths for declaration-chain processing, including deferred composites.
     */
    @NotNull
    private final List<XiniPath> chainPaths;
    /**
     * Usable section headers in document order.
     */
    @NotNull
    private final List<SectionDeclaration> sections;
    /**
     * Immutable lookup by path.
     */
    @NotNull
    private final Map<XiniPath, List<Declaration>> byPath;
    /**
     * Charged walk steps.
     */
    private final long steps;
    /**
     * Completion outcome of the walk.
     */
    @NotNull
    private final WalkTermination termination;
    /**
     * Value positions that source rendering must mask.
     */
    @NotNull
    private final List<Span> maskedRanges;
    /**
     * Whether the mask list is known to cover every secret value position.
     */
    private final boolean maskedRangesComplete;
    /**
     * Defined symbol references keyed by active declaration ordinal.
     */
    @NotNull
    private final Map<Integer, SymbolReference> symbolReferences;
    /**
     * Rejected composites that require a declared-type pass before they can become occurrences.
     */
    @NotNull
    private final List<DeferredComposite> deferredComposites;
    /**
     * Deferred composite ordinals for constant-time occurrence recognition.
     */
    @NotNull
    private final Set<Integer> deferredOrdinals;
    /**
     * Deferred composites by path in document order.
     */
    @NotNull
    private final Map<XiniPath, List<DeferredComposite>> deferredByPath;

    /**
     * Builds immutable ordered indexes without section declarations.
     *
     * @param file queried file
     * @param declarations declarations in document order
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @throws NullPointerException if an argument, declaration or termination is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending or steps are negative
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public FileEntries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @Range(from = 0, to = Long.MAX_VALUE) final long steps, @NotNull final WalkTermination termination) {
        this(file, declarations, List.of(), List.of(), new BitSet(), steps, termination, List.of(), true,
                Map.of(), List.of());
    }

    /**
     * Builds immutable ordered indexes for a completed or truncated walk.
     *
     * @param file queried file
     * @param declarations declarations in document order
     * @param sections usable section headers in document order
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @throws NullPointerException if an argument, declaration, section or termination is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending or steps are negative
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public FileEntries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections,
                @Range(from = 0, to = Long.MAX_VALUE) final long steps, @NotNull final WalkTermination termination) {
        this(file, declarations, sections, List.of(), new BitSet(), steps, termination, List.of(), true,
                Map.of(), List.of());
    }

    /**
     * Builds immutable ordered indexes and source-mask facts for a completed or truncated walk.
     *
     * @param file queried file
     * @param declarations declarations in document order
     * @param sections usable section headers in document order
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @param maskedRanges ascending, disjoint, non-adjacent value positions to mask
     * @param maskedRangesComplete whether every secret value position is represented
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending, steps are negative, or
     *                                  ranges are not ascending, disjoint, and non-adjacent
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public FileEntries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections,
                @Range(from = 0, to = Long.MAX_VALUE) final long steps, @NotNull final WalkTermination termination,
                @NotNull final List<Span> maskedRanges, final boolean maskedRangesComplete) {
        this(file, declarations, sections, List.of(), new BitSet(), steps, termination,
                maskedRanges, maskedRangesComplete, Map.of(), List.of());
    }

    /**
     * Builds immutable active and inactive declaration indexes.
     *
     * @param file queried file
     * @param declarations active declarations in document order
     * @param sections active usable section headers in document order
     * @param inactive inactive declarations in document order
     * @param conditional active declaration ordinals that stand in branch bodies
     * @param steps charged walk steps
     * @param termination the reason that entries are absent, when any
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending, an inactive or section
     *                                  ordinal differs from its index, a conditional bit is out of bounds, or steps are
     *                                  negative
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public FileEntries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, @NotNull final List<Declaration> inactive,
                @NotNull final BitSet conditional, @Range(from = 0, to = Long.MAX_VALUE) final long steps,
                @NotNull final WalkTermination termination) {
        this(file, declarations, sections, inactive, conditional, steps, termination, List.of(), true,
                Map.of(), List.of());
    }

    /**
     * Builds all immutable facts including deferred-composite reporting state.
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
     * @throws NullPointerException if an argument, collection element, map key or map value is {@code null}
     * @throws IllegalArgumentException if declaration ordinals are not strictly ascending, an inactive or section
     *                                  ordinal differs from its index, steps are negative, metadata is out of bounds,
     *                                  or ranges are not ascending, disjoint, and non-adjacent
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public FileEntries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, @NotNull final List<Declaration> inactive,
                @NotNull final BitSet conditional, @Range(from = 0, to = Long.MAX_VALUE) final long steps,
                @NotNull final WalkTermination termination, @NotNull final List<Span> maskedRanges,
                final boolean maskedRangesComplete, @NotNull final Map<Integer, SymbolReference> symbolReferences,
                @NotNull final List<DeferredComposite> deferredComposites) {
        this.file = Objects.requireNonNull(file, "file");
        Objects.requireNonNull(declarations, "declarations");
        Objects.requireNonNull(sections, "sections");
        Objects.requireNonNull(inactive, "inactive");
        Objects.requireNonNull(conditional, "conditional");
        if (steps < 0) {
            throw new IllegalArgumentException("steps must be nonnegative: " + steps);
        }
        final List<Declaration> copied = new ArrayList<>();
        final LinkedHashMap<XiniPath, List<Declaration>> mutable = new LinkedHashMap<>();
        int previousOrdinal = -1;
        for (final Declaration declaration : declarations) {
            final Declaration checked = Objects.requireNonNull(declaration, "declarations element");
            if (checked.ordinal() <= previousOrdinal) {
                throw new IllegalArgumentException("declaration ordinals must be strictly ascending");
            }
            copied.add(checked);
            mutable.computeIfAbsent(checked.path(), ignored -> new ArrayList<>()).add(checked);
            previousOrdinal = checked.ordinal();
        }
        final List<Declaration> copiedInactive = new ArrayList<>(inactive.size());
        int index = 0;
        for (final Declaration declaration : inactive) {
            final Declaration checked = Objects.requireNonNull(declaration, "inactive element");
            if (checked.ordinal() != index) {
                throw new IllegalArgumentException("inactive declaration ordinal must equal its index: " + index);
            }
            copiedInactive.add(checked);
            index++;
        }
        for (int ordinal = conditional.nextSetBit(0); ordinal >= 0; ordinal = conditional.nextSetBit(ordinal + 1)) {
            if (atOrdinal(copied, ordinal) == null) {
                throw new IllegalArgumentException("conditional declaration ordinal is out of bounds");
            }
        }
        final List<SectionDeclaration> copiedSections = new ArrayList<>(sections.size());
        index = 0;
        for (final SectionDeclaration section : sections) {
            final SectionDeclaration checked = Objects.requireNonNull(section, "sections element");
            if (checked.ordinal() != index) {
                throw new IllegalArgumentException("section ordinal must equal its index: " + index);
            }
            copiedSections.add(checked);
            index++;
        }
        final LinkedHashMap<XiniPath, List<Declaration>> immutable = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, List<Declaration>> entry : mutable.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.declarations = List.copyOf(copied);
        this.inactive = List.copyOf(copiedInactive);
        this.conditional = (BitSet) conditional.clone();
        this.paths = List.copyOf(immutable.keySet());
        this.sections = List.copyOf(copiedSections);
        this.byPath = Collections.unmodifiableMap(immutable);
        this.steps = steps;
        this.termination = Objects.requireNonNull(termination, "termination");
        Objects.requireNonNull(maskedRanges, "maskedRanges");
        final List<Span> copiedRanges = new ArrayList<>(maskedRanges.size());
        Span previous = null;
        for (final Span range : maskedRanges) {
            final Span checked = Objects.requireNonNull(range, "maskedRanges element");
            if (previous != null && checked.start() <= previous.end()) {
                throw new IllegalArgumentException("masked ranges must be ascending, disjoint, and non-adjacent");
            }
            copiedRanges.add(checked);
            previous = checked;
        }
        this.maskedRanges = List.copyOf(copiedRanges);
        this.maskedRangesComplete = maskedRangesComplete;
        Objects.requireNonNull(symbolReferences, "symbolReferences");
        final Map<Integer, SymbolReference> copiedReferences = new LinkedHashMap<>();
        for (final Map.Entry<Integer, SymbolReference> entry : symbolReferences.entrySet()) {
            final Integer key = Objects.requireNonNull(entry.getKey(), "symbolReferences key");
            final SymbolReference reference = Objects.requireNonNull(entry.getValue(), "symbolReferences value");
            if (atOrdinal(this.declarations, key) == null) {
                throw new IllegalArgumentException("symbol-reference declaration ordinal is out of bounds");
            }
            copiedReferences.put(key, reference);
        }
        this.symbolReferences = Collections.unmodifiableMap(copiedReferences);
        Objects.requireNonNull(deferredComposites, "deferredComposites");
        final List<DeferredComposite> copiedDeferred = new ArrayList<>(deferredComposites.size());
        final Set<Integer> copiedDeferredOrdinals = new HashSet<>();
        final Map<XiniPath, List<DeferredComposite>> mutableDeferredByPath = new LinkedHashMap<>();
        int previousDeferredOrdinal = -1;
        for (final DeferredComposite deferred : deferredComposites) {
            final DeferredComposite checked = Objects.requireNonNull(deferred, "deferredComposites element");
            if (checked.ordinal() <= previousDeferredOrdinal
                    || atOrdinal(this.declarations, checked.ordinal()) != null
                    || !copiedDeferredOrdinals.add(checked.ordinal())) {
                throw new IllegalArgumentException("deferred-composite ordinals must be unique and ascending");
            }
            copiedDeferred.add(checked);
            mutableDeferredByPath.computeIfAbsent(checked.path(), ignored -> new ArrayList<>()).add(checked);
            previousDeferredOrdinal = checked.ordinal();
        }
        final Map<XiniPath, List<DeferredComposite>> immutableDeferredByPath = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, List<DeferredComposite>> entry : mutableDeferredByPath.entrySet()) {
            immutableDeferredByPath.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.deferredComposites = List.copyOf(copiedDeferred);
        this.deferredOrdinals = Set.copyOf(copiedDeferredOrdinals);
        this.deferredByPath = Collections.unmodifiableMap(immutableDeferredByPath);
        final Map<XiniPath, Integer> firstStarts = new LinkedHashMap<>();
        for (final Declaration declaration : this.declarations) {
            firstStarts.putIfAbsent(declaration.path(), declaration.keySpan().start());
        }
        for (final DeferredComposite deferred : this.deferredComposites) {
            firstStarts.putIfAbsent(deferred.path(), deferred.keySpan().start());
        }
        this.chainPaths = firstStarts.entrySet().stream().sorted(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey).toList();
        this.visibleDeclarations = this.declarations;
    }

    /**
     * Returns the queried file key.
     *
     * @return the file key
     */
    @NotNull
    public FileKey file() { return this.file; }
    /**
     * Returns declarations in document order.
     *
     * @return the immutable declaration list
     */
    @NotNull
    public @Unmodifiable List<Declaration> declarations() { return this.visibleDeclarations; }

    /**
     * Returns declarations parsed from inactive branch bodies in document order.
     *
     * <p>Inactive declarations participate in no active lookup, path list, size, snapshot, script execution, or
 * binding.
     * Their ordinals index this list independently, and the number of distinct paths is bounded by the load key limit.
     *
     * @return immutable inactive declaration list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Declaration> inactive() {
        return this.inactive;
    }

    /**
     * Reports whether an active declaration stands inside any conditional branch body.
     *
     * @param declaration exact declaration element returned by {@link #declarations()}
     * @return whether the declaration is conditional
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the declaration is not its ordinal's element of this result
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean isConditional(@NotNull final Declaration declaration) {
        final Declaration checked = Objects.requireNonNull(declaration, "declaration");
        final int ordinal = checked.ordinal();
        if (atOrdinal(this.declarations, ordinal) != checked) {
            throw new IllegalArgumentException("declaration does not belong to this result");
        }
        return this.conditional.get(ordinal);
    }

    /**
     * Finds the declaration with one ordinal.
     *
     * <p>Ordinals ascend but have gaps, where a value was withheld.
     *
     * @param declarations declarations in ascending order of their ordinals
     * @param ordinal the ordinal
     * @return the declaration, or {@code null} when none has the ordinal
     * @since 0.2.0
     */
    @Nullable
    private static Declaration atOrdinal(@NotNull final List<Declaration> declarations, final int ordinal) {
        int low = 0;
        int high = declarations.size() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final Declaration candidate = declarations.get(middle);
            if (candidate.ordinal() == ordinal) {
                return candidate;
            }
            if (candidate.ordinal() < ordinal) {
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return null;
    }

    /**
     * Returns the symbol reference that an active declaration's value represents, if any.
     *
     * <p>The declaration is matched structurally at its ordinal so an equal query result may be used after evaluator
     * backdating. Inactive declarations and declarations from another result are rejected.
     *
     * @param declaration declaration returned by {@link #declarations()}, or an equal declaration at the same ordinal
     * @return defined symbol reference, or {@code null} when the declaration's value is not one symbol reference
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @throws IllegalArgumentException if the declaration is not its ordinal's element of this result
     */
    @Nullable
    @Contract(pure = true)
    public SymbolReference symbolReference(@NotNull final Declaration declaration) {
        final Declaration checked = Objects.requireNonNull(declaration, "declaration");
        final int ordinal = checked.ordinal();
        if (!checked.equals(atOrdinal(this.declarations, ordinal))) {
            throw new IllegalArgumentException("declaration does not belong to this result");
        }
        return this.symbolReferences.get(ordinal);
    }

    /**
     * Returns the number of active declarations whose value is one defined symbol reference.
     *
     * @return the symbol-reference count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int symbolReferenceCount() {
        return this.symbolReferences.size();
    }

    /**
     * Reports whether a declaration-chain candidate represents a deferred unit composite from this file.
     *
     * <p>Deferred composites do not occur in {@link #declarations()} or {@link #find(XiniPath)}. The declaration
     * chain creates its candidate only while applying a path-level type, and the query recognizes that candidate by
     * its source facts.
     *
     * @param declaration candidate declaration
     * @return whether the candidate must be re-inferred against its declared type
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Contract(pure = true)
    public boolean hasDeferredUnits(@NotNull final Declaration declaration) {
        final Declaration checked = Objects.requireNonNull(declaration, "declaration");
        return checked.resource().equals(this.file.resource()) && this.deferredOrdinals.contains(checked.ordinal());
    }

    /**
     * Finds the active list and map literals of one path that this result withholds from its declarations.
     *
     * <p>A literal with unit elements gets its value only from the type of its path, so it occurs neither in
     * {@link #declarations()} nor in {@link #find(XiniPath)}. When the path has no usable type, or the literal does not
     * fit it, the resolved snapshot has no occurrence for the line either, although the file defines the key. An editor
     * needs the line: its position, its annotation and its modifiers. The returned declarations carry no value, and
     * {@link #hasDeferredUnits(Declaration)} recognizes each of them.
     *
     * @param path normalized path to find
     * @return the immutable list of value-less declarations in document order, empty when nothing is withheld
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Declaration> findWithheld(@NotNull final XiniPath path) {
        final List<DeferredComposite> composites = this.deferredFind(path);
        if (composites.isEmpty()) {
            return List.of();
        }
        final List<Declaration> result = new ArrayList<>(composites.size());
        for (final DeferredComposite composite : composites) {
            result.add(composite.temporaryDeclaration(this.file));
        }
        return List.copyOf(result);
    }

    /**
     * Returns every path with a line that {@link #findWithheld(XiniPath)} finds.
     *
     * @return the immutable list of distinct paths in document order, empty when nothing is withheld
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> withheldPaths() {
        return List.copyOf(this.deferredByPath.keySet());
    }

    /**
     * Returns every active key that the file writes, withheld list and map literals included, in document order.
     *
     * <p>A check about the keys themselves uses this list instead of {@link #declarations()}: a key whose value waits
     * for a unit is written with the same path and the same modifiers as any other. Declarations that
     * {@link #hasDeferredUnits(Declaration)} recognizes carry no value, but do carry the span of it.
     *
     * @return the immutable list of written keys
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public List<Declaration> writtenKeys() {
        if (this.deferredComposites.isEmpty()) {
            return this.visibleDeclarations;
        }
        final List<Declaration> result = new ArrayList<>(
                this.visibleDeclarations.size() + this.deferredComposites.size());
        result.addAll(this.visibleDeclarations);
        for (final DeferredComposite composite : this.deferredComposites) {
            result.add(composite.temporaryDeclaration(this.file));
        }
        result.sort(Comparator.comparingInt(Declaration::ordinal));
        return List.copyOf(result);
    }

    /**
     * Finds rejected composites of one path for the declaration chain.
     *
     * <p>These records are not declarations and never contribute to the file-entry result. The chain creates a
     * temporary occurrence only while it re-infers the composite against a declared type.
     *
     * @param path normalized path to find
     * @return deferred composites in source order
     * @throws NullPointerException if {@code path} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Unmodifiable
    public List<DeferredComposite> deferredFind(@NotNull final XiniPath path) {
        final List<DeferredComposite> result = this.deferredByPath.get(Objects.requireNonNull(path, "path"));
        return result == null ? List.of() : result;
    }

    /**
     * Returns every usable written section header in document order.
     *
     * <p>Implicit parents and an INI header selecting the root are absent. Reopened sections remain separate elements,
     * and each declaration ordinal equals its list index.
     *
     * @return the immutable section-declaration list
     */
    @NotNull
    public @Unmodifiable List<SectionDeclaration> sections() { return this.sections; }

    /**
     * Returns source positions that a renderer must replace by a mask.
     *
     * <p>Ranges belong only to this file's source unit and are ascending, pairwise disjoint, and non-adjacent. They can
     * include entries omitted from {@link #declarations()} and a file-definition literal when a secret entry references
     * that symbol. The list is a redaction aid and never grants access to the values it covers.
     *
     * @return immutable masked ranges, empty when no secret value position was found
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Span> maskedRanges() {
        return this.maskedRanges;
    }

    /**
     * Reports whether {@link #maskedRanges()} is known to cover every secret value position in this file.
     *
     * <p>A frontend limit, unsupported language version, or range cap makes the result incomplete. A file without an
     * image or parsed view has no text to cover and is complete.
     *
     * @return whether source lines may be rendered using the supplied ranges
     */
    @Contract(pure = true)
    public boolean maskedRangesComplete() {
        return this.maskedRangesComplete;
    }

    /**
     * Returns distinct paths in first-declaration order.
     *
     * @return the immutable path list
     */
    @NotNull
    public @Unmodifiable List<XiniPath> paths() {
        return this.paths;
    }

    /**
     * Returns every path that the declaration chain must inspect, including deferred composites.
     *
     * <p>The package-private chain view keeps a rejected composite out of the file-entry lookup while allowing the
     * later declared-type pass to decide whether it becomes a real occurrence.
     *
     * @return immutable candidate path list in first-occurrence order
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> chainPaths() {
        return this.chainPaths;
    }

    /**
     * Finds all declarations of one path in document order.
     *
     * @param path normalized path to find
     * @return the immutable occurrence list, empty when unknown
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Declaration> find(@NotNull final XiniPath path) {
        return this.chainFind(path);
    }

    /**
     * Finds every chain candidate of one path, including rejected deferred composites.
     *
     * @param path normalized path to find
     * @return immutable occurrence list for declaration-chain processing
     * @throws NullPointerException if {@code path} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Unmodifiable
    public List<Declaration> chainFind(@NotNull final XiniPath path) {
        final List<Declaration> result = this.byPath.get(Objects.requireNonNull(path, "path"));
        return result == null ? List.of() : result;
    }

    /**
     * Returns the declaration count including duplicates.
     *
     * @return the declaration count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() { return this.visibleDeclarations.size(); }
    /**
     * Returns charged section and entry steps.
     *
     * @return the nonnegative step count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long steps() { return this.steps; }
    /**
     * Reports whether an item was skipped or a configured limit ended the walk.
     *
     * <p>A skipped item does not make the retained declarations a prefix of the source. The result remains immutable
     * and every accepted declaration remains available.
     *
     * @return whether the result omits an entry
     */
    public boolean isTruncated() { return this.termination != WalkTermination.COMPLETE; }

    /**
     * Reports whether refusing the next walk step ended the walk.
     *
     * <p>The snapshot uses this outcome to avoid charging merge work after the one load budget has already reported
     * its exhaustion. Other incomplete outcomes still charge the steps that the walk accepted.
     *
     * @return whether the load-step limit stopped the walk
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public boolean stoppedByStepLimit() { return this.termination == WalkTermination.STEP_LIMIT; }

    /**
     * Compares the file, declarations, activity metadata, sections, masks, symbol references, steps, and termination.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final FileEntries that
                && this.steps == that.steps && this.termination == that.termination
                && this.maskedRangesComplete == that.maskedRangesComplete
                && this.file.equals(that.file) && this.declarations.equals(that.declarations)
                && this.inactive.equals(that.inactive) && this.conditional.equals(that.conditional)
                && this.sections.equals(that.sections) && this.maskedRanges.equals(that.maskedRanges)
                && this.symbolReferences.equals(that.symbolReferences)
                && this.deferredComposites.equals(that.deferredComposites));
    }

    /**
     * Hashes every component used by structural equality.
     *
     * @return a deterministic structural hash
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = 31 * this.file.hashCode() + this.declarations.hashCode();
        result = 31 * result + this.inactive.hashCode();
        result = 31 * result + this.conditional.hashCode();
        result = 31 * result + this.sections.hashCode();
        result = 31 * result + Long.hashCode(this.steps);
        result = 31 * result + this.termination.ordinal();
        result = 31 * result + this.maskedRanges.hashCode();
        result = 31 * result + Boolean.hashCode(this.maskedRangesComplete);
        result = 31 * result + this.symbolReferences.hashCode();
        return 31 * result + this.deferredComposites.hashCode();
    }

    /**
     * Returns counts and the bounded file identity without values.
     *
     * @return a source-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "FileEntries["
                + bounded(ModelReports.displayName(this.file.resource())) + ", " + this.visibleDeclarations.size()
                + " declarations, " + this.paths().size() + " keys"
                + (this.sections.isEmpty() ? "]" : ", " + this.sections.size() + " sections]");
    }

    /**
     * Bounds identity text without splitting a surrogate pair.
     *
     * @param value identity text
     * @return bounded text
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Retains source facts for a rejected composite without admitting a declaration to file entries.
     *
     * @param path normalized path of the written key
     * @param span complete entry span
     * @param keySpan key token span
     * @param valueSpan composite value span
     * @param line one-based key line
     * @param column one-based key column in code points
     * @param typeSpan written type-reference span, or {@code null}
     * @param typeRef usable written type reference, or {@code null}
     * @param modifiers directly written modifiers
     * @param effectiveModifiers modifiers after inheritance
     * @param ordinal zero-based document-order occurrence index used by the declaration chain
     * @param findingsTruncated whether first-pass findings were truncated
     * @param elementMismatchReported whether the first pass emitted a composite mismatch
     * @author Erik Pförtner
     * @since 0.1.0
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public record DeferredComposite(@NotNull XiniPath path, @NotNull Span span, @NotNull Span keySpan,
                             @NotNull Span valueSpan,
                             @Range(from = 1, to = Integer.MAX_VALUE) int line,
                             @Range(from = 1, to = Integer.MAX_VALUE) int column,
                             @Nullable Span typeSpan, @Nullable TypeRef typeRef,
                             @NotNull ModifierSet modifiers, @NotNull ModifierSet effectiveModifiers,
                             @Range(from = 0, to = Integer.MAX_VALUE) int ordinal, boolean findingsTruncated,
                             boolean elementMismatchReported) {

        /**
         * Validates source facts retained for the deferred chain pass.
         *
         * @throws NullPointerException if a required component is {@code null}
         * @throws IllegalArgumentException if a position is below one or an annotation lacks its span
         */
        @ApiStatus.Internal
        @SuppressWarnings("RequireJavadocComplete")
        public DeferredComposite {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(keySpan, "keySpan");
            Objects.requireNonNull(valueSpan, "valueSpan");
            Objects.requireNonNull(modifiers, "modifiers");
            Objects.requireNonNull(effectiveModifiers, "effectiveModifiers");
            if (path.isRoot()) {
                throw new IllegalArgumentException("path must not be root");
            }
            if (line < 1 || column < 1) {
                throw new IllegalArgumentException("line and column must be at least one");
            }
            if (typeRef != null && typeSpan == null) {
                throw new IllegalArgumentException("a type reference requires its source span");
            }
        }

        /**
         * Creates the temporary occurrence consumed by declared-type conformance.
         *
         * @param file file that owns the source facts
         * @return a null-valued occurrence that is never retained in file entries
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @ApiStatus.Internal
        @NotNull
        public Declaration temporaryDeclaration(@NotNull final FileKey file) {
            final FileKey checked = Objects.requireNonNull(file, "file");
            return Declaration.of(this.path, checked.resource(), this.ordinal, this.span, this.keySpan,
                    this.valueSpan, this.line, this.column, null, this.typeSpan, this.typeRef)
                    .withModifiers(this.modifiers, this.effectiveModifiers);
        }
    }

    /**
     * Distinguishes the outcomes that make a per-file entry result incomplete.
     *
     * <p>Only {@link #STEP_LIMIT} proves that the load budget itself reported exhaustion. The snapshot must charge
     * the accepted walk work after every other outcome.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public enum WalkTermination {
        /**
         * The reader inspected every offered item.
         */
        COMPLETE,
        /**
         * The load-step budget refused the next item.
         */
        STEP_LIMIT,
        /**
         * The distinct-key limit ended the walk.
         */
        KEY_LIMIT,
        /**
         * A lexer or parser limit cut the source tree.
         */
        FRONTEND_LIMIT,
        /**
         * The per-walk diagnostic cap ended the walk.
         */
        DIAGNOSTIC_LIMIT,
        /**
         * An invalid path was skipped while the walk continued.
         */
        SKIPPED_ENTRIES
    }

    /**
     * Gives the model implementation the members of the package {@code entry} that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("removal")
    private static final class Calls implements EntryAccess.Calls {

        /**
         * Creates the implementation that {@link EntryAccess} holds.
         */
        Calls() {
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
        @Override
        @NotNull
        public FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, final long steps,
                @NotNull final WalkTermination termination) {
            return new FileEntries(file, declarations, sections, steps, termination);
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
         * @throws IllegalArgumentException if ordinals are not strictly ascending, steps are negative, or ranges
         *         overlap
         */
        @Override
        @NotNull
        public FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, final long steps,
                @NotNull final WalkTermination termination, @NotNull final List<Span> maskedRanges,
                final boolean maskedRangesComplete) {
            return new FileEntries(file, declarations, sections, steps, termination, maskedRanges,
                    maskedRangesComplete);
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
        @Override
        @NotNull
        public FileEntries entries(@NotNull final FileKey file, @NotNull final List<Declaration> declarations,
                @NotNull final List<SectionDeclaration> sections, @NotNull final List<Declaration> inactive,
                @NotNull final BitSet conditional, final long steps, @NotNull final WalkTermination termination,
                @NotNull final List<Span> maskedRanges, final boolean maskedRangesComplete,
                @NotNull final Map<Integer, SymbolReference> symbolReferences,
                @NotNull final List<DeferredComposite> deferredComposites) {
            return new FileEntries(file, declarations, sections, inactive, conditional, steps, termination,
                    maskedRanges, maskedRangesComplete, symbolReferences, deferredComposites);
        }

        /**
         * Returns the declarations of a path that the declaration chain sees.
         *
         * @param entries entries to ask
         * @param path absolute path
         * @return the declarations of the chain at that path, in document order
         */
        @Override
        @NotNull
        public List<Declaration> chainFind(@NotNull final FileEntries entries, @NotNull final XiniPath path) {
            return entries.chainFind(path);
        }

        /**
         * Returns the composites of a path that wait for the declared-type pass.
         *
         * @param entries entries to ask
         * @param path absolute path
         * @return the deferred composites at that path, in document order
         */
        @Override
        @NotNull
        public List<DeferredComposite> deferredFind(@NotNull final FileEntries entries,
                @NotNull final XiniPath path) {
            return entries.deferredFind(path);
        }

        /**
         * Reports whether the walk of the entries ended at its step limit.
         *
         * @param entries entries to ask
         * @return whether the step limit ended the walk
         */
        @Override
        public boolean stoppedByStepLimit(@NotNull final FileEntries entries) {
            return entries.stoppedByStepLimit();
        }

        /**
         * Creates the result of a path without a type declaration.
         *
         * @param path path of the key
         * @return a new undeclared result
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @Override
        @NotNull
        public DeclaredType undeclared(@NotNull final XiniPath path) {
            return DeclaredType.undeclared(path);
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
        @Override
        @NotNull
        public DeclaredType declared(@NotNull final XiniPath path, @NotNull final XiniType type,
                @Nullable final QuantityDeclaration quantity, @NotNull final Declaration site,
                @NotNull final List<Declaration> dissenting) {
            return DeclaredType.declared(path, type, quantity, site, dissenting);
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
        @Override
        @NotNull
        public DeclaredType invalid(@NotNull final XiniPath path, @NotNull final Declaration site,
                @NotNull final List<Declaration> dissenting) {
            return DeclaredType.invalid(path, site, dissenting);
        }

        /**
         * Reports whether a declaration is one of the dissenting declarations of a result.
         *
         * @param type result to ask
         * @param declaration declaration to look up
         * @return whether the declaration disagrees with the deciding one
         */
        @Override
        public boolean isDissenting(@NotNull final DeclaredType type, @NotNull final Declaration declaration) {
            return type.isDissenting(declaration);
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
        @Override
        @NotNull
        public KeyProvenance provenance(@NotNull final Declaration declaration, @NotNull final XiniOrigin origin,
                final int occurrence, final boolean winner) {
            return new KeyProvenance(declaration, origin, occurrence, winner);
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
        @Override
        @NotNull
        public ResolvedEntry resolved(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance,
                @Nullable final XiniType declaredType, @NotNull final ModifierSet modifiers) {
            return new ResolvedEntry(path, provenance, declaredType, modifiers);
        }
    }
}
