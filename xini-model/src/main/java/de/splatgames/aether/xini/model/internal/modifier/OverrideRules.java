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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.internal.header.FileGrants;
import de.splatgames.aether.xini.model.internal.merge.LoadPaths;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Applies the bounded cross-file override matrix to one path's ranked file layers.
 *
 * <p>Refused layers never enter the standing set and therefore do not constrain later candidates. Section seals and
 * chain-level protection are indexed independently, so refusal cannot erase protective facts collected from source.
 * The implementation is iterative and polls cancellation after every 1,024 matrix cells.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OverrideRules {

    /**
     * Prevents construction of the static helper.
     */
    private OverrideRules() {
        throw new AssertionError("no instances");
    }

    /**
     * Evaluates layers in ascending rank order and emits enabled diagnostics within a caller-supplied allowance.
     *
     * @param diagnostics active diagnostic collector
     * @param layers non-empty ranked layers
     * @param context immutable load-wide override context
     * @param remaining maximum diagnostics this evaluation may emit
     * @return accepted layer indexes, refused representatives, and emitted count
     * @throws NullPointerException if an argument or layer is {@code null}
     * @throws IllegalArgumentException if layers are empty or {@code remaining} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Verdict decide(@NotNull final Diagnostics diagnostics, @NotNull final List<Layer> layers,
                          @NotNull final Context context,
                          @Range(from = 0, to = Integer.MAX_VALUE) final int remaining) {
        Objects.requireNonNull(layers, "layers");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (layers.isEmpty()) {
            throw new IllegalArgumentException("override evaluation requires at least one layer");
        }
        if (remaining < 0) {
            throw new IllegalArgumentException("remaining must be non-negative: " + remaining);
        }
        final List<Integer> accepted = new ArrayList<>();
        final List<Declaration> refused = new ArrayList<>();
        final List<Layer> standing = new ArrayList<>();
        final List<Layer> protectiveLayers = new ArrayList<>();
        final ModuleAccess modules = new ModuleAccess(context.moduleTable());
        int reports = 0;
        long cells = 0L;
        int previousRank = -1;
        for (int index = 0; index < layers.size(); index++) {
            final Layer upper = Objects.requireNonNull(layers.get(index), "layers element");
            if (upper.rank() <= previousRank) {
                throw new IllegalArgumentException("layer ranks must be strictly ascending");
            }
            previousRank = upper.rank();
            if ((cells & 1_023L) == 0L) {
                context.cancellation().checkCancelled();
            }
            final ResourceId upperResource = OverrideReports.resource(context.graph(), upper.rank());
            final SectionDeclaration seal = context.paths().sealAbove(upper.representative().path(), upper.rank());
            if (seal != null) {
                if (reports < remaining && OverrideReports.sectionFinal(diagnostics, upper.representative(),
                        upperResource, seal, context.graph())) {
                    reports++;
                }
                refused.add(upper.representative());
                protectiveLayers.add(upper);
                cells++;
                continue;
            }

            final Layer existing = nearestStandingValue(standing);
            if (upper.form() == Form.DECLARATION && existing != null) {
                final ResourceId lowerResource = OverrideReports.resource(context.graph(), existing.rank());
                if (reports < remaining && OverrideReports.requiredAlreadyDefined(diagnostics,
                        upper.representative(), upperResource, existing.representative(), lowerResource,
                        OverrideReports.file(context.graph(), existing.rank()), context.graph())) {
                    reports++;
                }
                refused.add(upper.representative());
                protectiveLayers.add(upper);
                cells++;
                continue;
            }

            if (index == 0 && written(upper, XiniModifier.OVERRIDE)
                    && !context.scriptItemBelow().test(upper.rank())) {
                final String lastSegment = upper.representative().path().last();
                final List<String> siblings = context.paths().siblingNamesBelow(
                        OverrideReports.parent(upper.representative().path()), upper.rank()).stream()
                        .filter(candidate -> !candidate.equals(lastSegment)).toList();
                final String suggestion = EditDistance.bestMatch(lastSegment, siblings);
                final boolean replaceable = suggestion != null && context.replaceable().test(upper.rank(),
                        OverrideReports.parent(upper.representative().path()).child(suggestion));
                if (reports < remaining && OverrideReports.overridesNothing(diagnostics,
                        upper.representative(), suggestion, replaceable, context.graph(), upper.rank())) {
                    reports++;
                }
            }

            final Obstacles obstacles = obstacles(standing, upper.form(), written(upper, XiniModifier.OVERRIDE),
                    lower -> permitted(lower, upperResource, context, modules), context.cancellation());
            cells += standing.size();
            final Layer closed = obstacles.closed();
            final Layer targeted = obstacles.targeted();
            final boolean needsOverride = obstacles.needsOverride();
            final Layer scriptWitness = needsOverride && !upper.form().isScript() ? obstacles.scriptBelow() : upper;

            if (closed != null || targeted != null || needsOverride) {
                if (closed != null && reports < remaining) {
                    final ResourceId lowerResource = OverrideReports.resource(context.graph(), closed.rank());
                    if (OverrideReports.notOpen(diagnostics, upper.representative(), upperResource,
                            closed.representative(), lowerResource, context.graph(), obstacles.closedLayers() == 1,
                            written(upper, XiniModifier.OVERRIDE))) {
                        reports++;
                    }
                }
                if (needsOverride && reports < remaining) {
                    final Layer witness = Objects.requireNonNull(scriptWitness, "script witness");
                    final ResourceId witnessResource = OverrideReports.resource(context.graph(), witness.rank());
                    if (OverrideReports.overrideRequired(diagnostics, upper.representative(), upperResource,
                            witness.representative(), witnessResource, context.graph())) {
                        reports++;
                    }
                }
                if (targeted != null && reports < remaining) {
                    final ResourceId lowerResource = OverrideReports.resource(context.graph(), targeted.rank());
                    final ModuleName upperName = modules.table().nameOf(upperResource);
                    if (OverrideReports.notPermitted(diagnostics, upper.representative(), upperResource,
                            upper.document(), upperName, targeted.representative(), lowerResource, context.graph())) {
                        reports++;
                    }
                }
                refused.add(upper.representative());
                protectiveLayers.add(upper);
                continue;
            }

            accepted.add(index);
            if (!standing.isEmpty() && written(upper, XiniModifier.OVERRIDE)
                    && !seesAny(upper, standing, context.paths()) && reports < remaining) {
                final Layer lower = standing.getFirst();
                if (OverrideReports.siblingOverride(diagnostics, upper.representative(), upperResource,
                        OverrideReports.file(context.graph(), upper.rank()), lower.representative(),
                        OverrideReports.resource(context.graph(), lower.rank()),
                        OverrideReports.file(context.graph(), lower.rank()), context.graph())) {
                    reports++;
                }
            }
            final Layer deprecated = firstDeprecated(protectiveLayers);
            if (deprecated != null && reports < remaining) {
                final String message = deprecated.representative().effectiveModifiers().deprecation();
                if (message != null && OverrideReports.deprecatedOverride(diagnostics, upper.representative(),
                        upperResource, deprecated.representative(),
                        OverrideReports.resource(context.graph(), deprecated.rank()), message, context.graph())) {
                    reports++;
                }
            }
            if (!standing.isEmpty() && upper.form() == Form.DATA
                    && allData(standing) && !written(upper, XiniModifier.OVERRIDE)
                    && reports < remaining && OverrideReports.implicitOverride(diagnostics, upper.representative())) {
                reports++;
            }
            standing.add(upper);
            protectiveLayers.add(upper);
        }

        if (!standing.isEmpty() && standing.getLast().form() == Form.DECLARATION) {
            for (final Layer layer : standing) {
                if ((cells & 1_023L) == 0L) {
                    context.cancellation().checkCancelled();
                }
                cells++;
                if (layer.form() == Form.DECLARATION && reports < remaining
                        && OverrideReports.requiredUnfulfilled(diagnostics, layer.representative(),
                        OverrideReports.resource(context.graph(), layer.rank()), context.graph())) {
                    reports++;
                }
            }
        }
        return new Verdict(accepted, refused, reports);
    }

    /**
     * Finds what keeps one more definition from overriding the definitions that already stand.
     *
     * <p>The one rule of {@code final}, {@code open}, scripts and {@code override}: {@link #decide} reports by it, and
     * whoever asks whether a definition that is not written yet would be accepted asks it too.
     *
     * @param standing the accepted definitions below, the lowest first
     * @param upperForm the form of the definition above them
     * @param writesOverride whether that definition writes {@code override}
     * @param permits whether the targets of a lower {@code open} permit the upper file
     * @param cancellation cooperative token
     * @return the obstacles
     * @since 0.2.0
     */
    @NotNull
    public static Obstacles obstacles(@NotNull final List<Layer> standing, @NotNull final Form upperForm,
                                      final boolean writesOverride, @NotNull final Predicate<Layer> permits,
                                      @NotNull final Cancellation cancellation) {
        if (standing.size() == 1
                && standing.getFirst().representative().effectiveModifiers().contains(XiniModifier.FINAL)) {
            return new Obstacles(standing.getFirst(), 1, null, null, false);
        }
        Layer closed = null;
        int closedLayers = 0;
        Layer targeted = null;
        Layer scriptBelow = null;
        boolean needsOverride = false;
        final boolean upperScript = upperForm.isScript();
        int steps = 0;
        for (final Layer lower : standing) {
            if ((steps++ & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final ModifierSet lowerModifiers = lower.representative().effectiveModifiers();
            final boolean lowerScript = lower.form().isScript();
            if (lowerModifiers.contains(XiniModifier.FINAL)) {
                closedLayers++;
                if (closed == null) {
                    closed = lower;
                }
                continue;
            }
            if (lowerModifiers.contains(XiniModifier.OPEN)) {
                if (!permits.test(lower)) {
                    if (targeted == null) {
                        targeted = lower;
                    }
                } else if ((lowerScript || upperScript) && !writesOverride) {
                    needsOverride = true;
                    scriptBelow = lower;
                }
                continue;
            }
            if (lowerScript || (lower.form() == Form.DECLARATION && upperScript)
                    || (lower.form() == Form.DATA && upperScript)) {
                closedLayers++;
                if (closed == null) {
                    closed = lower;
                }
                if (lower.form() == Form.DATA && upperScript && !writesOverride) {
                    needsOverride = true;
                    scriptBelow = lower;
                }
            }
        }
        return new Obstacles(closed, closedLayers, targeted, scriptBelow, needsOverride);
    }

    /**
     * What keeps a definition from overriding the definitions below it.
     *
     * @param closed the first definition that does not let itself be overridden, or {@code null}
     * @param closedLayers number of definitions that do not let themselves be overridden
     * @param targeted the first definition whose {@code open} does not permit the upper file, or {@code null}
     * @param scriptBelow the last definition that made {@code override} necessary, or {@code null}
     * @param needsOverride whether the definition has to write {@code override} and does not
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Obstacles(@Nullable Layer closed, int closedLayers, @Nullable Layer targeted,
                            @Nullable Layer scriptBelow, boolean needsOverride) {
    }

    /**
     * Finds the nearest lower-ranked standing value layer.
     *
     * @param standing accepted lower layers
     * @return highest-ranked non-declaration layer, or {@code null}
     */
    @Nullable
    private static Layer nearestStandingValue(@NotNull final List<Layer> standing) {
        for (int index = standing.size() - 1; index >= 0; index--) {
            final Layer layer = standing.get(index);
            if (layer.form() != Form.DECLARATION) {
                return layer;
            }
        }
        return null;
    }

    /**
     * Reports whether a modifier is written directly on a layer representative.
     *
     * @param layer layer to inspect
     * @param modifier direct condition
     * @return whether the modifier is written
     */
    private static boolean written(@NotNull final Layer layer, @NotNull final XiniModifier modifier) {
        return layer.representative().modifiers().contains(modifier);
    }

    /**
     * Checks every restricted target of one lower open layer.
     *
     * @param lower lower layer
     * @param upperResource overriding file identity
     * @param context load context
     * @param modules lazy module table access
     * @return whether the open condition permits the file
     */
    private static boolean permitted(@NotNull final Layer lower, @NotNull final ResourceId upperResource,
                                     @NotNull final Context context, @NotNull final ModuleAccess modules) {
        final ResourceId lowerResource = OverrideReports.resource(context.graph(), lower.rank());
        return permits(lower.representative().effectiveModifiers().openTargets(), upperResource, modules::table,
                () -> Objects.requireNonNull(context.grants().apply(lowerResource), "file grants"));
    }

    /**
     * Decides whether the targets of an {@code open} modifier permit one file; the one place that resolves them.
     *
     * @param targets the written targets, empty for plain {@code open}
     * @param upperResource the overriding file
     * @param modules lazy module table access
     * @param grants lazy resolved file targets of the file that writes the modifier
     * @return whether the overriding file may override
     */
    public static boolean permits(@NotNull final List<OpenTarget> targets, @NotNull final ResourceId upperResource,
                           @NotNull final Supplier<ModuleTable> modules,
                           @NotNull final Supplier<FileGrants> grants) {
        if (targets.isEmpty()) {
            return true;
        }
        FileGrants resolved = null;
        for (final OpenTarget target : targets) {
            if (target.isModule()) {
                if (ModuleName.check(target.text()) == null
                        && modules.get().isMember(ModuleName.of(target.text()), upperResource)) {
                    return true;
                }
            } else {
                if (resolved == null) {
                    resolved = grants.get();
                }
                if (upperResource.equals(resolved.target(target.text()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether the overriding file includes at least one standing lower file.
     *
     * @param upper overriding layer
     * @param standing lower standing layers
     * @param paths visibility index
     * @return whether one lower file is visible
     */
    private static boolean seesAny(@NotNull final Layer upper, @NotNull final List<Layer> standing,
                                   @NotNull final LoadPaths paths) {
        for (final Layer lower : standing) {
            if (paths.sees(upper.rank(), lower.rank())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the lowest-ranked standing layer with a readable deprecation message.
     *
     * @param standing lower standing layers
     * @return deprecated layer, or {@code null}
     */
    @Nullable
    private static Layer firstDeprecated(@NotNull final List<Layer> standing) {
        for (final Layer lower : standing) {
            if (lower.representative().effectiveModifiers().contains(XiniModifier.DEPRECATED)
                    && lower.representative().effectiveModifiers().deprecation() != null) {
                return lower;
            }
        }
        return null;
    }

    /**
     * Reports whether every standing lower layer has data form.
     *
     * @param standing lower standing layers
     * @return whether all forms are data
     */
    private static boolean allData(@NotNull final List<Layer> standing) {
        for (final Layer lower : standing) {
            if (lower.form() != Form.DATA) {
                return false;
            }
        }
        return true;
    }

    /**
     * Represents one file's non-empty occurrences of a path and its same-file winner.
     *
     * @param rank document rank
     * @param document defining document
     * @param occurrences public occurrences in document order
     * @param representative same-file winner
     * @param form representative form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Layer(int rank, @NotNull XiniDocument document,
                 @NotNull @Unmodifiable List<Declaration> occurrences,
                 @NotNull Declaration representative, @NotNull Form form) {

        /**
         * Copies occurrences and validates membership.
         *
         * @throws NullPointerException if a reference component or occurrence is {@code null}
         * @throws IllegalArgumentException if rank is negative, occurrences are empty, or the representative is absent
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Layer {
            if (rank < 0) {
                throw new IllegalArgumentException("rank must be non-negative: " + rank);
            }
            Objects.requireNonNull(document, "document");
            occurrences = List.copyOf(Objects.requireNonNull(occurrences, "occurrences"));
            Objects.requireNonNull(representative, "representative");
            Objects.requireNonNull(form, "form");
            if (occurrences.isEmpty()) {
                throw new IllegalArgumentException("a layer requires an occurrence");
            }
            if (!occurrences.contains(representative)) {
                throw new IllegalArgumentException("representative must belong to occurrences");
            }
        }
    }

    /**
     * Classifies an occurrence for the override permission matrix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * Literal or structured data.
         */
        DATA,
        /**
         * Computed script value.
         */
        COMPUTED,
        /**
         * Valueless required declaration.
         */
        DECLARATION,
        /**
         * Future non-writing function occurrence.
         */
        FUNCTION,
        /**
         * Future writing function occurrence.
         */
        WRITING_FUNCTION;

        /**
         * Classifies one current declaration.
         *
         * @param declaration declaration to classify
         * @return data, computed, or required declaration form
         * @throws NullPointerException if {@code declaration} is {@code null}
         */
        @NotNull
        public static Form of(@NotNull final Declaration declaration) {
            Objects.requireNonNull(declaration, "declaration");
            if (declaration.value() instanceof XiniValue.Script) {
                return COMPUTED;
            }
            if (declaration.value() == null && declaration.modifiers().contains(XiniModifier.REQUIRED)) {
                return DECLARATION;
            }
            return DATA;
        }

        /**
         * Reports whether this form executes script logic.
         *
         * @return whether script opt-in rules apply
         */
        private boolean isScript() {
            return this == COMPUTED || this == FUNCTION || this == WRITING_FUNCTION;
        }
    }

    /**
     * Supplies immutable load facts and lazily demanded grant indexes.
     *
     * @param graph ranked source graph
     * @param paths path, seal, and visibility index
     * @param moduleTable lazy module table supplier
     * @param grants lazy per-resource quoted grant lookup
     * @param cancellation cooperative token
     * @param scriptItemBelow whether a file ranked below the given rank holds a function or a check at the path
     * under decision
     * @param replaceable whether the file of the given rank can override the given path, which it does not define yet
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Context(@NotNull XiniSourceGraph graph, @NotNull LoadPaths paths,
                   @NotNull Supplier<ModuleTable> moduleTable,
                   @NotNull Function<ResourceId, FileGrants> grants,
                   @NotNull Cancellation cancellation,
                   @NotNull IntPredicate scriptItemBelow,
                   @NotNull BiPredicate<Integer, XiniPath> replaceable) {

        /**
         * Creates a context for a path that no function or check of a lower file takes.
         *
         * @param graph ranked source graph
         * @param paths path, seal, and visibility index
         * @param moduleTable lazy module table supplier
         * @param grants lazy per-resource quoted grant lookup
         * @param cancellation cooperative token
         * @throws NullPointerException if an argument is {@code null}
         */
        public Context(@NotNull final XiniSourceGraph graph, @NotNull final LoadPaths paths,
                @NotNull final Supplier<ModuleTable> moduleTable,
                @NotNull final Function<ResourceId, FileGrants> grants,
                @NotNull final Cancellation cancellation) {
            this(graph, paths, moduleTable, grants, cancellation, _ -> false, (_, _) -> true);
        }

        /**
         * Validates context components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Context {
            Objects.requireNonNull(graph, "graph");
            Objects.requireNonNull(paths, "paths");
            Objects.requireNonNull(moduleTable, "moduleTable");
            Objects.requireNonNull(grants, "grants");
            Objects.requireNonNull(cancellation, "cancellation");
            Objects.requireNonNull(scriptItemBelow, "scriptItemBelow");
            Objects.requireNonNull(replaceable, "replaceable");
        }
    }

    /**
     * Returns the immutable result of one path evaluation.
     *
     * @param acceptedLayerIndexes accepted indexes into the supplied layer list
     * @param refusedRepresentatives refused same-file winners in layer order
     * @param emittedReportCount number of diagnostics emitted by the evaluation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Verdict(@NotNull @Unmodifiable List<Integer> acceptedLayerIndexes,
                   @NotNull @Unmodifiable List<Declaration> refusedRepresentatives,
                   int emittedReportCount) {

        /**
         * Copies lists and validates the count.
         *
         * @throws NullPointerException if a list or element is {@code null}
         * @throws IllegalArgumentException if the report count is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Verdict {
            acceptedLayerIndexes = List.copyOf(Objects.requireNonNull(acceptedLayerIndexes,
                    "acceptedLayerIndexes"));
            refusedRepresentatives = List.copyOf(Objects.requireNonNull(refusedRepresentatives,
                    "refusedRepresentatives"));
            if (emittedReportCount < 0) {
                throw new IllegalArgumentException("emittedReportCount must be non-negative");
            }
        }
    }

    /**
     * Memoizes the lazily demanded module table for one path decision.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModuleAccess {

        /**
         * Original lazy supplier.
         */
        @NotNull
        private final Supplier<ModuleTable> supplier;
        /**
         * Demanded table, or {@code null} before first module target.
         */
        @Nullable
        private ModuleTable table;

        /**
         * Stores the supplier without invoking it.
         *
         * @param supplier lazy table supplier
         * @throws NullPointerException if {@code supplier} is {@code null}
         */
        private ModuleAccess(@NotNull final Supplier<ModuleTable> supplier) {
            this.supplier = Objects.requireNonNull(supplier, "supplier");
        }

        /**
         * Demands and memoizes the table.
         *
         * @return non-null table
         */
        @NotNull
        private ModuleTable table() {
            if (this.table == null) {
                this.table = Objects.requireNonNull(this.supplier.get(), "module table");
            }
            return this.table;
        }

    }
}
