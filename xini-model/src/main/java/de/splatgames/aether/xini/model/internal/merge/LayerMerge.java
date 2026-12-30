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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.internal.access.EntryAccess;
import de.splatgames.aether.xini.model.internal.access.SnapshotAccess;
import de.splatgames.aether.xini.model.internal.entry.ConformanceStep;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.entry.ScriptItemPaths;
import de.splatgames.aether.xini.model.internal.entry.TypeAnnotations;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.modifier.OverrideReports;
import de.splatgames.aether.xini.model.internal.modifier.OverrideRules;
import de.splatgames.aether.xini.model.internal.modifier.ProtectionScan;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.LocalKeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Implements load-wide path indexing, declaration chains, and snapshot assembly.
 *
 * <p>All input-shaped walks are iterative, bounded by load limits or already bounded graph collections, and poll the
 * query cancellation token. Path insertion order follows the highest-ranked defining file, while chain occurrences
 * remain in ascending rank.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
final class LayerMerge {

    /**
     * Conservative dependency allowance below the framework execution-frame ceiling.
     */
    private static final int DEPENDENCY_ALLOWANCE = 1_040_000;

    /**
     * Prevents construction of the static helper.
     */
    private LayerMerge() {
        throw new AssertionError("no instances");
    }

    /**
     * Indexes the distinct admitted paths and their defining document ranks.
     *
     * @param context active query context
     * @param key load key
     * @return immutable path index
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static LoadPaths paths(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        if (graph.root() == null) {
            return new LoadPaths(List.of(), Map.of(), false);
        }
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key);
        final Map<XiniPath, List<Integer>> descendingRanks = new LinkedHashMap<>();
        final List<FileEntries> entriesByRank = new ArrayList<>(Collections.nCopies(graph.size(), null));
        boolean truncated = false;
        boolean reported = false;
        int inspected = 0;
        for (int rank = graph.documents().size() - 1; rank >= 0; rank--) {
            final XiniDocument document = graph.documents().get(rank);
            final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
            final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(key, image.resource()));
            entriesByRank.set(rank, entries);
            for (final XiniPath path : entries.chainPaths()) {
                if ((inspected & 1_023) == 0) {
                    context.checkCancelled();
                }
                inspected++;
                final List<Integer> ranks = descendingRanks.get(path);
                if (ranks != null) {
                    ranks.add(rank);
                    continue;
                }
                if (descendingRanks.size() == options.limits().maxKeys()) {
                    truncated = true;
                    if (!reported) {
                        final List<Declaration> declarations = EntryAccess.chainFind(entries, path);
                        ModelReports.limit(context.diagnostics(), declarations.isEmpty()
                                        ? EntryAccess.deferredFind(entries, path).getFirst().keySpan()
                                        : declarations.getFirst().keySpan(), document.unit().name(),
                                options.limits().maxKeys(), "keys",
                                "raise the limit with `LoadLimits.withMaxKeys(int)`");
                        reported = true;
                    }
                    continue;
                }
                final List<Integer> firstRanks = new ArrayList<>();
                firstRanks.add(rank);
                descendingRanks.put(path, firstRanks);
            }
        }
        final List<XiniPath> admitted = List.copyOf(descendingRanks.keySet());
        final Map<XiniPath, int[]> ascendingRanks = new HashMap<>();
        for (final XiniPath path : admitted) {
            final List<Integer> ranks = Objects.requireNonNull(descendingRanks.get(path), "path ranks");
            Collections.reverse(ranks);
            final int[] copied = new int[ranks.size()];
            for (int index = 0; index < ranks.size(); index++) {
                copied[index] = ranks.get(index);
            }
            ascendingRanks.put(path, copied);
        }
        final LoadPaths.Builder builder = LoadPaths.builder(
                admitted, ascendingRanks, truncated, graph.documents().size());
        for (int rank = 0; rank < graph.documents().size(); rank++) {
            if ((rank & 1_023) == 0) {
                context.checkCancelled();
            }
            final FileEntries entries = Objects.requireNonNull(entriesByRank.get(rank), "file entries");
            for (final SectionDeclaration section : entries.sections()) {
                if (section.modifiers().contains(XiniModifier.FINAL)) {
                    builder.seal(section.path(), rank, section);
                }
            }
            int occurrence = 0;
            boolean needsVisibility = false;
            for (final Declaration declaration : entries.declarations()) {
                if ((occurrence & 1_023) == 0) {
                    context.checkCancelled();
                }
                occurrence++;
                final ModifierSet effectiveModifiers = declaration.effectiveModifiers();
                if (!effectiveModifiers.contains(XiniModifier.LOCAL)
                        && ascendingRanks.containsKey(declaration.path())) {
                    builder.definition(declaration.path(), rank, declaration.value() != null);
                }
                needsVisibility |= effectiveModifiers.contains(XiniModifier.LOCAL)
                        || declaration.modifiers().contains(XiniModifier.OVERRIDE);
            }
            for (final XiniPath path : entries.chainPaths()) {
                for (final FileEntries.DeferredComposite deferred : EntryAccess.deferredFind(entries, path)) {
                    if ((occurrence & 1_023) == 0) {
                        context.checkCancelled();
                    }
                    occurrence++;
                    final ModifierSet effectiveModifiers = deferred.effectiveModifiers();
                    if (!effectiveModifiers.contains(XiniModifier.LOCAL)
                            && ascendingRanks.containsKey(deferred.path())) {
                        builder.definition(deferred.path(), rank, false);
                    }
                    needsVisibility |= effectiveModifiers.contains(XiniModifier.LOCAL)
                            || deferred.modifiers().contains(XiniModifier.OVERRIDE);
                }
            }
            if (needsVisibility) {
                final ResourceId viewer = Objects.requireNonNull(
                        graph.documents().get(rank).image(), "loaded image").resource();
                for (final ResourceId target : graph.visibleFrom(viewer)) {
                    builder.visible(rank, graph.rank(target));
                }
            }
        }
        final LoadPaths result = builder.build();
        int reports = reportSectionConditions(context, graph, entriesByRank, result, ModelProviders.MAX_FORWARDED);
        reports += SecretKeySections.report(context, graph, entriesByRank, ModelProviders.MAX_FORWARDED - reports);
        reportOpaqueIniNames(context, key, graph, result, ModelProviders.MAX_FORWARDED - reports);
        return result;
    }

    /**
     * Reports whether a file below a rank holds a public function or check at a path.
     *
     * @param context active query context
     * @param reference the load and the path
     * @param graph ranked source graph
     * @param rank exclusive upper rank
     * @return whether such an item exists
     */
    private static boolean scriptItemBelow(@NotNull final QueryContext context, @NotNull final KeyRef reference,
                                           @NotNull final XiniSourceGraph graph, final int rank) {
        for (int lower = 0; lower < rank && lower < graph.documents().size(); lower++) {
            final XiniFileImage image = graph.documents().get(lower).image();
            if (image != null && context.get(ScriptItemPaths.OF, new FileKey(reference.load(), image.resource()))
                    .contains(reference.path())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a file can override a key that the files below it define.
     *
     * @param context active query context
     * @param reference the load
     * @param graph ranked source graph
     * @param rank rank of the file
     * @param path the key
     * @return {@code false} if the file has the key already, or if a definition below it is closed
     * @since 0.2.0
     */
    private static boolean isReplaceable(@NotNull final QueryContext context, @NotNull final KeyRef reference,
                                         @NotNull final XiniSourceGraph graph, final int rank,
                                         @NotNull final XiniPath path) {
        for (int lower = 0; lower <= rank && lower < graph.documents().size(); lower++) {
            final XiniFileImage image = graph.documents().get(lower).image();
            if (image == null) {
                return false;
            }
            final FileKey file = new FileKey(reference.load(), image.resource());
            final List<Declaration> found =
                    EntryAccess.chainFind(context.get(XiniModelQueries.FILE_ENTRIES, file), path);
            if (context.get(ScriptItemPaths.OF, file).contains(path) || lower == rank && !found.isEmpty()) {
                return false;
            }
            for (final Declaration declaration : found) {
                if (declaration.effectiveModifiers().contains(XiniModifier.FINAL)
                        || declaration.value() instanceof XiniValue.Script
                        && !declaration.effectiveModifiers().contains(XiniModifier.OPEN)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns the ranks that define one path without extending a single-file query graph.
     *
     * <p>A load-wide path query is useful only when ranks from several files must be united. For at most one document,
     * the already indexed file entries answer membership directly and preserve the single-file query graph.
     *
     * @param context active query context
     * @param reference path and load key
     * @param graph source graph for the load
     * @return ascending defining ranks, or an empty array when the path is absent
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static int[] definingRanks(@NotNull final QueryContext context, @NotNull final KeyRef reference,
                               @NotNull final XiniSourceGraph graph) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(graph, "graph");
        if (graph.documents().size() > 1) {
            return context.get(ModelQueries.LOAD_PATHS, reference.load()).ranks(reference.path());
        }
        if (graph.documents().isEmpty()) {
            return new int[0];
        }
        final XiniFileImage image = graph.documents().getFirst().image();
        if (image == null) {
            return new int[0];
        }
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(reference.load(), image.resource()));
        return EntryAccess.chainFind(entries, reference.path()).isEmpty()
                && EntryAccess.deferredFind(entries, reference.path()).isEmpty()
                ? new int[0] : new int[]{0};
    }

    /**
     * Selects the load-wide index while retaining the single-file query graph.
     *
     * @param context active query context
     * @param key load key
     * @param graph source graph for the load
     * @return immutable path index
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static LoadPaths pathIndex(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                       @NotNull final XiniSourceGraph graph) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(graph, "graph");
        return graph.documents().size() <= 1
                ? paths(context, key) : context.get(ModelQueries.LOAD_PATHS, key);
    }

    /**
     * Chooses the resolver that knows the type an occurrence has to conform to.
     *
     * <p>The type belongs to the file that declares it, which is not always the file of the occurrence. When neither
     * the annotation nor the occurrence is in a file of version 1.1 or later, the resolver of the occurrence answers.
     *
     * @param context active query context
     * @param load containing load
     * @param expected declared type of the path
     * @param occurrence occurrence to conform
     * @param own resolver of the file of the occurrence
     * @return the resolver to use
     * @since 0.2.0
     */
    @NotNull
    private static TypeResolver typeResolver(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                             @NotNull final DeclaredType expected,
                                             @NotNull final Declaration occurrence, @NotNull final TypeResolver own) {
        final Declaration site = expected.site();
        if (site == null || expected.type() == null) {
            return own;
        }
        final FileKey siteFile = new FileKey(load, site.resource());
        if (context.get(XiniModelQueries.HEADER, siteFile).versionMinor() < TypeAnnotations.RANKED_SINCE
                && context.get(XiniModelQueries.HEADER, new FileKey(load, occurrence.resource())).versionMinor()
                < TypeAnnotations.RANKED_SINCE) {
            return own;
        }
        final ResourceId origin = ModelProviders.scriptOrigin(context, load, site,
                context.get(ModelQueries.NAMEABLE_QUANTITIES, siteFile));
        if (origin == null || origin.equals(occurrence.resource())) {
            return own;
        }
        final TypeResolver declaring = context.inputOrNull(XiniModelQueries.TYPE_RESOLVER, new FileKey(load, origin));
        return declaring == null ? TypeResolver.NONE : declaring;
    }

    /**
     * Builds one path's cross-file declaration chain.
     *
     * @param context active query context
     * @param reference path and load key
     * @return declaration chain, empty when the path is not admitted
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static DeclarationChain chain(@NotNull final QueryContext context, @NotNull final KeyRef reference) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(reference, "reference");
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, reference.load());
        final int[] ranks = definingRanks(context, reference, graph);
        if (ranks.length == 0) {
            return DeclarationChain.empty(reference.path());
        }
        final LoadPaths paths = graph.documents().size() > 1
                ? context.get(ModelQueries.LOAD_PATHS, reference.load())
                : new LoadPaths(List.of(reference.path()), Map.of(reference.path(), ranks), false);
        final LoadProtection protection = ProtectionScan.demand(context, reference.load(), graph);
        final ModifierSet loadModifiers = protection.at(reference.path());
        final List<RawOccurrence> conformanceOccurrences = new ArrayList<>();
        int reports = 0;
        for (final int rank : ranks) {
            context.checkCancelled();
            final XiniDocument document = graph.documents().get(rank);
            final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
            final FileKey file = new FileKey(reference.load(), image.resource());
            final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, file);
            final List<Declaration> inFile = EntryAccess.chainFind(entries, reference.path());
            final List<FileEntries.DeferredComposite> deferredInFile =
                    EntryAccess.deferredFind(entries, reference.path());
            if (inFile.isEmpty() && deferredInFile.isEmpty()) {
                continue;
            }
            final TypeResolver supplied = context.inputOrNull(XiniModelQueries.TYPE_RESOLVER, file);
            final TypeResolver resolver = supplied == null ? TypeResolver.NONE : supplied;
            final Supplier<NameableQuantities> quantities =
                    () -> context.get(ModelQueries.NAMEABLE_QUANTITIES, file);
            final Supplier<AnnotationNames> names = () -> context.get(XiniModelQueries.ANNOTATION_NAMES, file);
            final List<RawOccurrence> inDocument = new ArrayList<>(inFile.size() + deferredInFile.size());
            for (final Declaration original : inFile) {
                final boolean publicOccurrence = !original.effectiveModifiers().contains(XiniModifier.LOCAL);
                inDocument.add(new RawOccurrence(original, document, resolver, publicOccurrence,
                        entries.symbolReference(original), false, false, false, quantities, names));
            }
            for (final FileEntries.DeferredComposite deferred : deferredInFile) {
                final Declaration temporary = deferred.temporaryDeclaration(file);
                final boolean publicOccurrence = !deferred.effectiveModifiers().contains(XiniModifier.LOCAL);
                inDocument.add(new RawOccurrence(temporary, document, resolver, publicOccurrence, null,
                        true, deferred.findingsTruncated(), deferred.elementMismatchReported(), quantities,
                        names));
            }
            inDocument.sort((left, right) -> Integer.compare(
                    left.declaration().keySpan().start(), right.declaration().keySpan().start()));
            conformanceOccurrences.addAll(inDocument);
        }
        boolean hasAnnotation = false;
        boolean secret = false;
        final List<Declaration> prepared = new ArrayList<>(conformanceOccurrences.size());
        final List<SymbolReference> symbolReferences = new ArrayList<>(conformanceOccurrences.size());
        final List<XiniDocument> documents = new ArrayList<>(conformanceOccurrences.size());
        final List<TypeResolver> resolvers = new ArrayList<>(conformanceOccurrences.size());
        final List<Boolean> publicSites = new ArrayList<>(conformanceOccurrences.size());
        final List<Boolean> deferredUnits = new ArrayList<>(conformanceOccurrences.size());
        final List<Boolean> deferredFindingsTruncated = new ArrayList<>(conformanceOccurrences.size());
        final List<Boolean> deferredElementMismatches = new ArrayList<>(conformanceOccurrences.size());
        final List<Supplier<NameableQuantities>> quantities = new ArrayList<>(conformanceOccurrences.size());
        final java.util.IdentityHashMap<Declaration, Integer> indexes = new java.util.IdentityHashMap<>();
        for (int index = 0; index < conformanceOccurrences.size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            final RawOccurrence site = conformanceOccurrences.get(index);
            final Declaration original = site.declaration();
            final ModifierSet effective = site.publicOccurrence()
                    ? loadModifiers.union(original.effectiveModifiers()) : original.effectiveModifiers();
            final Declaration protectedOccurrence = original.withModifiers(original.modifiers(), effective);
            final XiniValue value = protectedOccurrence.value();
            final Declaration wrapped = protectedOccurrence.isSecret() && value != null
                    && !(value instanceof XiniValue.Secret) && !(value instanceof XiniValue.Script)
                    ? protectedOccurrence.withValue(XiniValue.secret(value)) : protectedOccurrence;
            prepared.add(wrapped);
            symbolReferences.add(site.symbolReference());
            documents.add(site.document());
            resolvers.add(site.resolver());
            publicSites.add(site.publicOccurrence());
            deferredUnits.add(site.deferredUnits());
            deferredFindingsTruncated.add(site.deferredFindingsTruncated());
            deferredElementMismatches.add(site.deferredElementMismatchReported());
            quantities.add(site.quantities());
            hasAnnotation |= site.publicOccurrence() && wrapped.hasTypeAnnotation();
        }
        final DeclaredType declared = hasAnnotation
                ? context.get(XiniModelQueries.DECLARED_TYPE, reference)
                : EntryAccess.undeclared(reference.path());
        final int[] reportCounter = {reports};
        final List<Declaration> conformed = new ArrayList<>(conformanceOccurrences.size());
        final List<XiniDocument> conformedDocuments = new ArrayList<>(conformanceOccurrences.size());
        final List<ConformedSite> accepted = new ArrayList<>(conformanceOccurrences.size());
        final List<Declaration> conformedLocals = new ArrayList<>();
        DeclaredType localType = EntryAccess.undeclared(reference.path());
        final boolean masksSecrets = MessageMasking.masks(context, reference.load());
        for (int index = 0; index < prepared.size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            final Declaration occurrence = prepared.get(index);
            final DeclaredType expected;
            if (publicSites.get(index)) {
                expected = declared;
            } else if (index > 0 && !publicSites.get(index - 1)
                    && prepared.get(index - 1).resource().equals(occurrence.resource())) {
                expected = localType;
            } else {
                localType = context.get(XiniModelQueries.LOCAL_DECLARED_TYPE,
                        new LocalKeyRef(new FileKey(reference.load(), occurrence.resource()), reference.path()));
                expected = localType;
            }
            final Declaration conformedOccurrence = ConformanceStep.apply(context.diagnostics(), documents.get(index),
                    occurrence, symbolReferences.get(index), expected,
                    typeResolver(context, reference.load(), expected, occurrence, resolvers.get(index)),
                    context.cancellation(), deferredUnits.get(index), deferredFindingsTruncated.get(index),
                    deferredElementMismatches.get(index),
                    masksSecrets, quantities.get(index),
                    conformanceOccurrences.get(index).names(), reportCounter);
            if (!(deferredUnits.get(index) && conformedOccurrence.value() == null)) {
                final ConformedSite site = new ConformedSite(conformedOccurrence, documents.get(index),
                        publicSites.get(index), prepared.get(index).value() != null);
                accepted.add(site);
                if (!site.publicOccurrence()) {
                    conformedLocals.add(conformedOccurrence);
                }
                if (site.publicOccurrence()) {
                    indexes.put(conformedOccurrence, conformed.size());
                    conformed.add(conformedOccurrence);
                    conformedDocuments.add(site.document());
                    secret |= conformedOccurrence.isSecret();
                }
            }
        }
        final List<PublicSite> precedingPublic = new ArrayList<>();
        final List<OverrideRules.Layer> layers = new ArrayList<>();
        boolean reportLimit = false;
        int start = 0;
        while (start < accepted.size()) {
            final ConformedSite first = accepted.get(start);
            final int rank = graph.rank(Objects.requireNonNull(first.document().image(), "loaded image").resource());
            int end = start + 1;
            while (end < accepted.size()) {
                final XiniDocument document = accepted.get(end).document();
                final XiniFileImage candidateImage = Objects.requireNonNull(document.image(), "loaded image");
                final int candidateRank = graph.rank(candidateImage.resource());
                if (candidateRank != rank) {
                    break;
                }
                end++;
            }
            final XiniDocument document = first.document();
            final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
            final boolean firstWins = document.level() == XiniLevel.INI
                    && document.options().profile() == XiniProfile.WINDOWS;
            final boolean parserReports = document.level() == XiniLevel.INI
                    && document.options().profile() == XiniProfile.CONFIGPARSER
                    && reference.path().length() > 1;
            final List<Declaration> publicInFile = new ArrayList<>();
            final List<Declaration> localInFile = new ArrayList<>();
            Declaration firstValue = null;
            for (int index = start; index < end; index++) {
                final ConformedSite site = accepted.get(index);
                final Declaration occurrence = site.declaration();
                if (index > start && !parserReports && reportCounter[0] < ModelProviders.MAX_FORWARDED) {
                    ModelReports.duplicate(context.diagnostics(), document.level(), reference.path(),
                            first.declaration(), occurrence, firstWins ? "first" : "last");
                    reportCounter[0]++;
                } else if (index > start && !parserReports && !reportLimit) {
                    ModelReports.limit(context.diagnostics(), null, document.unit().name(),
                            ModelProviders.MAX_FORWARDED, "diagnostics", null);
                    reportLimit = true;
                }
                if (site.publicOccurrence()) {
                    publicInFile.add(occurrence);
                    if (firstValue == null && site.hasValue()) {
                        firstValue = occurrence;
                    }
                } else {
                    localInFile.add(occurrence);
                }
            }
            for (final Declaration local : localInFile) {
                PublicSite witness = null;
                for (final PublicSite candidate : precedingPublic) {
                    if (paths.sees(rank, candidate.rank())) {
                        witness = candidate;
                        break;
                    }
                }
                if (witness != null && reportCounter[0] < ModelProviders.MAX_FORWARDED
                        && OverrideReports.localHides(context.diagnostics(), local, image.resource(),
                        witness.declaration(), OverrideReports.resource(graph, witness.rank()),
                        OverrideReports.file(graph, witness.rank()), graph)) {
                    reportCounter[0]++;
                } else if (witness != null && reportCounter[0] >= ModelProviders.MAX_FORWARDED && !reportLimit) {
                    ModelReports.limit(context.diagnostics(), local.keySpan(), document.unit().name(),
                            ModelProviders.MAX_FORWARDED, "diagnostics", null);
                    reportLimit = true;
                }
            }
            if (!publicInFile.isEmpty()) {
                for (final Declaration declaration : publicInFile) {
                    precedingPublic.add(new PublicSite(rank, declaration));
                }
                final Declaration representative = !firstWins ? publicInFile.getLast()
                        : firstValue == null ? publicInFile.getFirst() : firstValue;
                layers.add(new OverrideRules.Layer(rank, document, publicInFile, representative,
                        OverrideRules.Form.of(representative)));
            }
            start = end;
        }
        final OverrideRules.Verdict verdict;
        if (layers.isEmpty()) {
            verdict = new OverrideRules.Verdict(List.of(), List.of(), 0);
        } else {
            final OverrideRules.Context overrideContext = new OverrideRules.Context(graph, paths,
                    () -> context.get(XiniModelQueries.MODULE_TABLE, reference.load()),
                    resource -> context.get(ModelQueries.GRANTS, new FileKey(reference.load(), resource)),
                    context.cancellation(), below -> scriptItemBelow(context, reference, graph, below),
                    (rank, path) -> isReplaceable(context, reference, graph, rank, path));
            verdict = OverrideRules.decide(context.diagnostics(), layers, overrideContext,
                    Math.max(0, ModelProviders.MAX_FORWARDED - reportCounter[0]));
            reportCounter[0] += verdict.emittedReportCount();
        }
        if (conformed.isEmpty()) {
            return DeclarationChain.empty(reference.path()).withLocals(conformedLocals);
        }
        if (reportCounter[0] < ModelProviders.MAX_FORWARDED) {
            reportCounter[0] += LayerChecks.exclusiveUnion(context.diagnostics(), reference.path(), protection,
                    conformed, ModelProviders.MAX_FORWARDED - reportCounter[0]);
        }
        if (!secret && declared.status() == DeclaredType.Status.UNDECLARED
                && reportCounter[0] < ModelProviders.MAX_FORWARDED) {
            reportCounter[0] += LayerChecks.kindChanges(context.diagnostics(), conformed, conformedDocuments,
                    ModelProviders.MAX_FORWARDED - reportCounter[0]);
        }
        final int winner;
        if (verdict.acceptedLayerIndexes().isEmpty()) {
            winner = layers.isEmpty() ? conformed.size() - 1 : -1;
        } else {
            final OverrideRules.Layer winningLayer = layers.get(verdict.acceptedLayerIndexes().getLast());
            final Integer index = indexes.get(winningLayer.representative());
            winner = index == null ? conformed.size() - 1 : index;
        }
        final List<Declaration> refused = new ArrayList<>(verdict.refusedRepresentatives().size());
        for (final Declaration declaration : verdict.refusedRepresentatives()) {
            final Integer index = indexes.get(declaration);
            if (index != null) {
                refused.add(conformed.get(index));
            }
        }
        return DeclarationChain.of(reference.path(), conformed, winner, declared.type(), refused)
                .withLocals(conformedLocals);
    }

    /**
     * Resolves every admitted path and all section declarations into a snapshot.
     *
     * @param context active query context
     * @param key load key
     * @param files public file descriptors in root-first descending-rank order
     * @param byResource loaded descriptors by canonical identity
     * @return successful possibly truncated snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniResolvedSnapshot snapshot(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                         @NotNull final List<XiniFile> files,
                                         @NotNull final Map<ResourceId, LoadedXiniFile> byResource) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(byResource, "byResource");
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key);
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        final XiniDocument root = Objects.requireNonNull(graph.root(), "successful root");
        final LoadPaths pathIndex = pathIndex(context, key, graph);
        final Map<ResourceId, FileEntries> entriesByResource = new HashMap<>();
        final List<SectionDeclaration> sections = new ArrayList<>();
        boolean truncated = pathIndex.isTruncated();
        boolean stepReported = false;
        long used = 0L;
        for (final XiniFile file : files) {
            final LoadedXiniFile loaded = (LoadedXiniFile) file;
            final FileEntries fileEntries = context.get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(key, loaded.resource()));
            entriesByResource.put(loaded.resource(), fileEntries);
            sections.addAll(fileEntries.sections());
            truncated |= fileEntries.isTruncated();
            stepReported |= EntryAccess.stoppedByStepLimit(fileEntries);
            used = saturatedAdd(used, fileEntries.steps());
        }
        final int dependencyBound = Math.max(0, DEPENDENCY_ALLOWANCE - 2 * files.size());
        int merge = Math.min(pathIndex.paths().size(), dependencyBound);
        if (merge < pathIndex.paths().size()) {
            ModelReports.limit(context.diagnostics(), null, root.unit().name(), dependencyBound, "keys", null);
            truncated = true;
        }
        if (!stepReported) {
            final long maximum = options.limits().maxLoadSteps();
            if (used > maximum) {
                ModelReports.limit(context.diagnostics(), null, root.unit().name(), maximum, "load steps",
                        "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                merge = 0;
                truncated = true;
            } else {
                final long remaining = maximum - used;
                if (remaining < merge) {
                    merge = (int) remaining;
                    final XiniPath omitted = pathIndex.paths().get(merge);
                    final int[] ranks = pathIndex.ranks(omitted);
                    final XiniDocument document = graph.documents().get(ranks[ranks.length - 1]);
                    final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
                    final Declaration declaration = EntryAccess.chainFind(Objects.requireNonNull(
                            entriesByResource.get(image.resource()), "file entries"), omitted).getFirst();
                    ModelReports.limit(context.diagnostics(), declaration.keySpan(), document.unit().name(), maximum,
                            "load steps", "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                    truncated = true;
                }
            }
        }
        final List<KeyRef> references = new ArrayList<>(merge);
        for (int index = 0; index < merge; index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            references.add(new KeyRef(key, pathIndex.paths().get(index)));
        }
        final List<DeclarationChain> chains = context.forkAll(XiniModelQueries.DECLARATION_CHAIN, references);
        final List<ResolvedEntry> entries = new ArrayList<>(chains.size());
        for (final DeclarationChain chain : chains) {
            context.checkCancelled();
            if (chain.winner() == null) {
                continue;
            }
            final List<KeyProvenance> provenance = new ArrayList<>(chain.size());
            for (int occurrence = 0; occurrence < chain.size(); occurrence++) {
                if ((occurrence & 1_023) == 0) {
                    context.checkCancelled();
                }
                final Declaration declaration = chain.occurrences().get(occurrence);
                final LoadedXiniFile file = Objects.requireNonNull(byResource.get(declaration.resource()),
                        "defining file descriptor");
                provenance.add(EntryAccess.provenance(declaration,
                        XiniOrigin.of(file, declaration.line(), declaration.column(), false), occurrence,
                        occurrence == chain.winnerIndex()));
            }
            entries.add(EntryAccess.resolved(chain.path(), provenance, chain.declaredType(), chain.modifiers()));
        }
        return SnapshotAccess.snapshot(key, true, truncated, files, entries, sections);
    }

    /**
     * Adds non-negative counters with saturation.
     *
     * @param left first counter
     * @param right second counter
     * @return saturated sum
     */
    private static long saturatedAdd(final long left, final long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    /**
     * Reports section-level override and required conditions against public prefix facts.
     *
     * @param context active query context
     * @param graph source graph
     * @param entriesByRank active entries by document rank
     * @param paths complete load path index
     * @param maximum maximum reports to emit
     * @return emitted report count
     */
    private static int reportSectionConditions(@NotNull final QueryContext context,
                                               @NotNull final XiniSourceGraph graph,
                                               @NotNull final List<FileEntries> entriesByRank,
                                               @NotNull final LoadPaths paths, final int maximum) {
        int reports = 0;
        int inspected = 0;
        for (int rank = 0; rank < entriesByRank.size(); rank++) {
            final FileEntries entries = Objects.requireNonNull(entriesByRank.get(rank), "file entries");
            for (final SectionDeclaration section : entries.sections()) {
                if ((inspected & 1_023) == 0) {
                    context.checkCancelled();
                }
                inspected++;
                if (section.modifiers().contains(XiniModifier.OVERRIDE)
                        && !paths.definedBelow(section.path(), rank)) {
                    if (reports == maximum) {
                        ModelReports.limit(context.diagnostics(), section.pathSpan(),
                                graph.documents().get(rank).unit().name(), maximum, "diagnostics", null);
                        return reports;
                    }
                    if (OverrideReports.sectionOverridesNothing(context.diagnostics(), section, graph, rank)) {
                        reports++;
                    }
                }
                if (section.modifiers().contains(XiniModifier.REQUIRED)
                        && !paths.valueAbove(section.path(), rank)) {
                    if (reports == maximum) {
                        ModelReports.limit(context.diagnostics(), section.pathSpan(),
                                graph.documents().get(rank).unit().name(), maximum, "diagnostics", null);
                        return reports;
                    }
                    if (OverrideReports.sectionRequiredUnfulfilled(context.diagnostics(), section, graph)) {
                        reports++;
                    }
                }
            }
        }
        return reports;
    }

    /**
     * Reports opaque INI segments that sit beside a structured XINI path.
     *
     * @param context active query context
     * @param key load key
     * @param graph source graph
     * @param paths admitted path index
     * @param maximum maximum reports to emit
     * @return emitted report count
     */
    private static int reportOpaqueIniNames(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                            @NotNull final XiniSourceGraph graph,
                                            @NotNull final LoadPaths paths, final int maximum) {
        int reports = 0;
        for (final XiniPath iniPath : paths.paths()) {
            context.checkCancelled();
            final Expansion expansion = expand(iniPath);
            if (expansion.path().equals(iniPath) || paths.ranks(expansion.path()).length == 0) {
                continue;
            }
            final DeclarationSite ini = firstSite(context, key, graph, paths.ranks(iniPath), iniPath, XiniLevel.INI);
            final DeclarationSite xini = firstSite(
                    context, key, graph, paths.ranks(expansion.path()), expansion.path(), XiniLevel.XINI);
            if (ini == null || xini == null) {
                continue;
            }
            if (reports == maximum) {
                if (maximum > 0) {
                    ModelReports.limit(context.diagnostics(), null, xini.document().unit().name(),
                            ModelProviders.MAX_FORWARDED, "diagnostics", null);
                }
                return reports;
            }
            if (context.diagnostics().isEnabled(XiniPathCodes.OPAQUE_INI_NAME, xini.declaration().keySpan())) {
                final Diagnostic diagnostic = Diagnostic.builder(XiniPathCodes.OPAQUE_INI_NAME,
                                XiniPathCodes.OPAQUE_INI_NAME.message(
                                        Arg.code("name", ModelReports.bounded(expansion.opaqueSegment())),
                                        Arg.path("file", ModelReports.boundedFileName(ini.document().unit().name())),
                                        Arg.code("path", ModelReports.bounded(expansion.path().toString()))))
                        .primary(xini.declaration().keySpan(), null)
                        .secondary(ini.declaration().keySpan(), "one segment here")
                        .build();
                context.diagnostics().emit(diagnostic);
                reports++;
            }
        }
        return reports;
    }

    /**
     * Finds the lowest-ranked public occurrence of one path at one language level.
     *
     * @param context active query context
     * @param key load key
     * @param graph source graph
     * @param ranks ascending defining ranks
     * @param path key path
     * @param level required language level
     * @return first declaration site, or {@code null}
     */
    @Nullable
    private static DeclarationSite firstSite(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                             @NotNull final XiniSourceGraph graph, @NotNull final int[] ranks,
                                             @NotNull final XiniPath path, @NotNull final XiniLevel level) {
        for (final int rank : ranks) {
            final XiniDocument document = graph.documents().get(rank);
            if (document.level() != level) {
                continue;
            }
            final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
            final List<Declaration> declarations = context.get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(key, image.resource())).find(path);
            for (final Declaration declaration : declarations) {
                if (!declaration.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                    return new DeclarationSite(document, declaration);
                }
            }
        }
        return null;
    }

    /**
     * Expands every INI segment that is itself a structured dotted XINI path.
     *
     * @param path opaque candidate path
     * @return expanded path and first expanded segment
     */
    @NotNull
    private static Expansion expand(@NotNull final XiniPath path) {
        final List<String> segments = new ArrayList<>();
        String opaque = "";
        for (final String segment : path.segments()) {
            final XiniPath parsed = XiniPath.tryParse(segment);
            if (parsed != null && parsed.length() > 1) {
                if (opaque.isEmpty()) {
                    opaque = segment;
                }
                segments.addAll(parsed.segments());
            } else {
                segments.add(segment);
            }
        }
        return new Expansion(XiniPath.of(segments.toArray(String[]::new)), opaque);
    }

    /**
     * One declaration with the facts needed for conformance before local entries leave the resolved chain.
     *
     * @param declaration original declaration
     * @param document containing document
     * @param resolver file-local named-type resolver
     * @param publicOccurrence whether the declaration remains in the resolved chain
     * @param symbolReference reference that supplied the value, or {@code null}
     * @param deferredUnits whether the rejected composite contains unit-shaped elements
     * @param deferredFindingsTruncated whether first-pass findings truncated
     * @param deferredElementMismatchReported whether first-pass reporting emitted a mismatch
     * @param quantities lazy registry of the quantity types the own file can name
     * @param names lazy meanings that the own file gives to type names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RawOccurrence(@NotNull Declaration declaration, @NotNull XiniDocument document,
                                 @NotNull TypeResolver resolver, boolean publicOccurrence,
                                 @Nullable SymbolReference symbolReference, boolean deferredUnits,
                                 boolean deferredFindingsTruncated, boolean deferredElementMismatchReported,
                                 @NotNull Supplier<NameableQuantities> quantities,
                                 @NotNull Supplier<AnnotationNames> names) {

        /**
         * Validates record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RawOccurrence {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(resolver, "resolver");
            Objects.requireNonNull(quantities, "quantities");
            Objects.requireNonNull(names, "names");
        }
    }

    /**
     * One conformed occurrence retained for post-conformance declaration processing.
     *
     * @param declaration conformed declaration
     * @param document containing document
     * @param publicOccurrence whether the declaration remains in the resolved chain
     * @param hasValue whether the entry writes a value, even one that its type refused
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConformedSite(@NotNull Declaration declaration, @NotNull XiniDocument document,
                                 boolean publicOccurrence, boolean hasValue) {

        /**
         * Validates record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ConformedSite {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(document, "document");
        }
    }

    /**
     * One public declaration paired with its document rank for local-hiding checks.
     *
     * @param rank defining document rank
     * @param declaration public declaration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PublicSite(int rank, @NotNull Declaration declaration) {

        /**
         * Validates record components.
         *
         * @throws NullPointerException if {@code declaration} is {@code null}
         * @throws IllegalArgumentException if {@code rank} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        private PublicSite {
            if (rank < 0) {
                throw new IllegalArgumentException("rank must be non-negative: " + rank);
            }
            Objects.requireNonNull(declaration, "declaration");
        }
    }

    /**
     * Expanded path and first opaque segment.
     *
     * @param path expanded path
     * @param opaqueSegment first segment that expanded, or empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Expansion(@NotNull XiniPath path, @NotNull String opaqueSegment) {

        /**
         * Validates one expansion.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Expansion {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(opaqueSegment, "opaqueSegment");
        }
    }

    /**
     * Lowest-ranked declaration and its document.
     *
     * @param document containing document
     * @param declaration declaration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeclarationSite(@NotNull XiniDocument document, @NotNull Declaration declaration) {

        /**
         * Validates one site.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DeclarationSite {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(declaration, "declaration");
        }
    }
}
