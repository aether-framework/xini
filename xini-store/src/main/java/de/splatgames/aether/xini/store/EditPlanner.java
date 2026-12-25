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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.nodes.syntax.anchor.AnchorMap;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.document.DocumentPaths;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.store.internal.Bounded;
import de.splatgames.aether.xini.store.internal.ItemNames;
import de.splatgames.aether.xini.store.internal.LineStyle;
import de.splatgames.aether.xini.store.internal.LiteralRespeller;
import de.splatgames.aether.xini.store.internal.Placement;
import de.splatgames.aether.xini.store.internal.Spelling;
import de.splatgames.aether.xini.store.internal.StyleInference;
import de.splatgames.aether.xini.store.internal.TypeSpelling;
import de.splatgames.aether.xini.store.internal.XiniAnchors;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Plans policy-controlled source changes against one successfully loaded model state.
 *
 * <p>Planning changes no source text and reports ordinary refusal as a {@link PlanResult}. Per-file syntax anchors and
 * style fallbacks are built lazily and cached only after complete cancellable construction.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=planSet :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
 *         #xini 1
 *         [server]
 *         port = 8080
 *         """.getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
 * final LoadKey load = LoadKey.of(found.resource());
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
 *         .build();
 * final PlanResult result = EditPlanner.builder(evaluator, load).build().planSet(
 *         XiniPath.of("server", "port"), XiniValue.of(9090), ChangeLog.empty());
 * return result.outcome() + " "
 *         + Objects.requireNonNull(result.change(), "planned change").spelling();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Planning contract</h2>
 * A planner targets active definitions in the loaded graph and never changes an inactive branch. A refusal carries one
 * leading error diagnostic rather than throwing. Exceptions report caller misuse, cancellation, a host policy failure,
 * or an inconsistent loaded model. At INI level, equality and spelling use INI-compatible value text, so a numeric
 * caller value is unchanged when it produces the loaded token. A planned secret value remains accessible only through
 * the change value and source spelling; summaries and diagnostics omit it.
 *
 * <h2>Performance</h2>
 * A planning operation is linear in the loaded files and declarations it must inspect. Loaded-model limits bound those
 * collections, and input-proportional planning loops poll the supplied cancellation token. Anchor and style indexes are
 * retained per file after complete construction.
 *
 * <h2>Thread safety</h2>
 * An instance is mutable through its lazy caches, is not thread-safe, and is confined to one writer lock. Returned
 * requests, changes, and results are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class EditPlanner {

    /**
     * Maximum UTF-16 length of a displayed file identity.
     */
    private static final int MAX_FILE_DISPLAY = 256;
    /**
     * Maximum UTF-16 length of diagnostic host text.
     */
    private static final int MAX_HOST_TEXT = 1_024;

    /**
     * Query evaluator retaining the loaded model state.
     */
    @NotNull
    private final QueryEvaluator evaluator;
    /**
     * Load query key.
     */
    @NotNull
    private final LoadKey load;
    /**
     * Loaded source graph.
     */
    @NotNull
    private final XiniSourceGraph graph;
    /**
     * Resolved snapshot.
     */
    @NotNull
    private final XiniResolvedSnapshot snapshot;
    /**
     * Write policy.
     */
    @NotNull
    private final XiniWritePolicy policy;
    /**
     * File-operation provider.
     */
    @NotNull
    private final XiniFileStore fileStore;
    /**
     * In-memory resources marked read-only by the host.
     */
    @NotNull
    private final Set<ResourceId> readOnly;
    /**
     * Caller-identified function and check paths.
     */
    @NotNull
    private final Set<XiniPath> scriptItems;
    /**
     * Loaded file images in root-first order.
     */
    @NotNull
    private final List<XiniFileImage> files;
    /**
     * Source verdicts indexed by graph rank.
     */
    private final XiniWritability @NotNull [] sourceVerdicts;
    /**
     * Anchor maps indexed by graph rank.
     */
    private final AnchorMap @Nullable [] anchorMaps;
    /**
     * File-wide style fallbacks indexed by graph rank.
     */
    private final LineStyle @Nullable [] styleFallbacks;
    /**
     * Name mappings indexed by graph rank.
     */
    private final DocumentNames @Nullable [] documentNames;

    /**
     * Stores one successfully built planner.
     *
     * @param builder validated builder state
     * @param graph loaded graph
     * @param snapshot loaded snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    private EditPlanner(@NotNull final Builder builder, @NotNull final XiniSourceGraph graph,
                        @NotNull final XiniResolvedSnapshot snapshot) {
        final Builder checkedBuilder = Objects.requireNonNull(builder, "builder");
        this.evaluator = checkedBuilder.evaluator;
        this.load = checkedBuilder.load;
        this.graph = Objects.requireNonNull(graph, "graph");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.policy = builder.policy;
        this.fileStore = builder.fileStore;
        this.readOnly = builder.readOnly;
        this.scriptItems = builder.scriptItems;
        final List<XiniFileImage> ordered = new ArrayList<>(graph.size());
        for (int rank = graph.documents().size() - 1; rank >= 0; rank--) {
            ordered.add(Objects.requireNonNull(graph.documents().get(rank).image(), "loaded image"));
        }
        this.files = List.copyOf(ordered);
        this.sourceVerdicts = new XiniWritability[graph.size()];
        this.anchorMaps = new AnchorMap[graph.size()];
        this.styleFallbacks = new LineStyle[graph.size()];
        this.documentNames = new DocumentNames[graph.size()];
    }

    /**
     * Starts a planner builder for one model load.
     *
     * @param evaluator evaluator configured for the load
     * @param load load query key
     * @return a new builder with defining-file policy and disk storage
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load) {
        return new Builder(Objects.requireNonNull(evaluator, "evaluator"), Objects.requireNonNull(load, "load"));
    }

    /**
     * Plans a set using the default insertion target and no cancellation request.
     *
     * <p>A set replaces a pending script replacement for the same path, because that pending change already makes the
     * stored result a literal. A computed source value without such a pending replacement is refused with
     * {@code XINI4002}.
     *
     * @param path non-root key path
     * @param value requested model value
     * @param log current pending changes
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     */
    @NotNull
    public PlanResult planSet(@NotNull final XiniPath path, @NotNull final XiniValue value,
                              @NotNull final ChangeLog log) {
        return this.planSet(path, value, log, null, Cancellation.NONE);
    }

    /**
     * Plans a set with an optional insertion target and cooperative cancellation.
     *
     * @param path non-root key path
     * @param value requested model value
     * @param log current pending changes
     * @param into explicit target used only when the path is absent, or {@code null}
     * @param cancellation cooperative token
     * @return complete planning result
     * @throws NullPointerException if a required argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public PlanResult planSet(@NotNull final XiniPath path, @NotNull final XiniValue value,
                              @NotNull final ChangeLog log, @Nullable final XiniFileImage into,
                              @NotNull final Cancellation cancellation) {
        requirePath(path);
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (this.scriptItems.contains(path)) {
            return refused(path, XiniWritability.COMPUTED,
                    diagnostic(XiniWriteCodes.NOT_SETTABLE, pathArgs(path, "form", "a function or check"), null,
                            null, null));
        }
        final KeyFacts entry = this.keyFacts(path, cancellation);
        return entry == null ? this.planInsertion(path, value, log, into, cancellation)
                : this.planUpdate(path, value, log, entry, cancellation);
    }

    /**
     * Plans removal without a cancellation request.
     *
     * @param path non-root key path
     * @param comments attached-comment handling policy
     * @param log current pending changes
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     */
    @NotNull
    public PlanResult planRemove(@NotNull final XiniPath path, @NotNull final CommentPolicy comments,
                                 @NotNull final ChangeLog log) {
        return this.planRemove(path, comments, log, Cancellation.NONE);
    }

    /**
     * Plans removal with cooperative cancellation.
     *
     * @param path non-root key path
     * @param comments attached-comment handling policy
     * @param log current pending changes
     * @param cancellation cooperative token
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public PlanResult planRemove(@NotNull final XiniPath path, @NotNull final CommentPolicy comments,
                                 @NotNull final ChangeLog log, @NotNull final Cancellation cancellation) {
        requirePath(path);
        Objects.requireNonNull(comments, "comments");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (this.scriptItems.contains(path)) {
            return refused(path, XiniWritability.COMPUTED,
                    diagnostic(XiniWriteCodes.NOT_SETTABLE, pathArgs(path, "form", "a function or check"), null,
                            null, null));
        }
        final KeyFacts entry = this.keyFacts(path, cancellation);
        if (entry == null) {
            final PendingChange pending = log.find(path);
            final PlanResult.Outcome outcome = pending != null && pending.kind() == XiniWriteRequest.Kind.INSERT
                    ? PlanResult.Outcome.REVERTED : PlanResult.Outcome.UNCHANGED;
            return PlanResult.withoutChange(outcome, path, XiniWritability.WRITABLE, List.of());
        }
        final Declaration winner = entry.winner();
        final ModifierSet modifiers = entry.modifiers();
        if (modifiers.contains(XiniModifier.READ_ONLY)) {
            return this.readOnlyRefusal(path, winner.keySpan(), modifiers);
        }
        if (modifiers.contains(XiniModifier.REQUIRED)) {
            return refused(path, XiniWritability.WRITABLE,
                    diagnostic(XiniWriteCodes.REQUIRED, pathArgs(path), winner.keySpan(), "required key", null));
        }
        if (modifiers.contains(XiniModifier.VOLATILE)) {
            return PlanResult.withoutChange(PlanResult.Outcome.VOLATILE, path,
                    XiniWritability.VOLATILE_ONLY, List.of());
        }
        final List<Declaration> occurrences = new ArrayList<>(entry.occurrences());
        occurrences.sort(Comparator.comparingInt(
                (Declaration item) -> this.graph.rank(item.resource())).reversed()
                .thenComparingInt(item -> item.keySpan().start()));
        final List<XiniFileImage> defining = new ArrayList<>();
        ResourceId lastResource = null;
        for (final Declaration occurrence : occurrences) {
            cancellation.checkCancelled();
            final ResourceId resource = occurrence.resource();
            if (!resource.equals(lastResource)) {
                defining.add(this.image(resource));
                lastResource = resource;
            }
            final XiniWritability source = this.sourceVerdict(resource);
            if (source != XiniWritability.WRITABLE) {
                return this.notWritable(path, resource, source, occurrence.keySpan());
            }
        }
        final PlannedRequest request = this.request(XiniWriteRequest.Kind.REMOVE, path,
                this.image(winner.resource()), defining, null, modifiers.asSet(), cancellation);
        final DecisionTarget selected = this.applyPolicy(request, winner.resource(), true,
                isComputed(this.fileEntries(winner.resource()), winner), modifiers, path);
        if (selected.failure() != null) {
            return selected.failure();
        }
        final List<WriteTarget> targets = new ArrayList<>(occurrences.size());
        final List<RankedNote> rankedNotes = new ArrayList<>();
        for (final Declaration occurrence : occurrences) {
            cancellation.checkCancelled();
            final XiniDocument document = this.document(occurrence.resource());
            final ActiveItems active = this.activeItems(occurrence.resource());
            final boolean conditional = active.isConditional(occurrence.span().start());
            targets.add(WriteTarget.definition(occurrence.resource(),
                    this.anchorOf(document, occurrence, cancellation), occurrence.line(), conditional));
            if (conditional) {
                rankedNotes.add(new RankedNote(this.graph.rank(occurrence.resource()), occurrence.keySpan().start(),
                        conditionalNote(path, occurrence.keySpan())));
            }
        }
        for (int rank = this.graph.documents().size() - 1; rank >= 0; rank--) {
            cancellation.checkCancelled();
            final ResourceId resource = Objects.requireNonNull(
                    this.graph.documents().get(rank).image(), "loaded image").resource();
            for (final Declaration inactive : this.fileEntries(resource).inactive()) {
                cancellation.checkCancelled();
                if (inactive.path().equals(path)) {
                    rankedNotes.add(new RankedNote(rank, inactive.keySpan().start(),
                            inactiveNote(path, inactive.keySpan())));
                    break;
                }
            }
        }
        rankedNotes.sort(Comparator.comparingInt(RankedNote::rank).reversed()
                .thenComparingInt(RankedNote::offset)
                .thenComparing(note -> note.diagnostic().code().id()));
        final List<Diagnostic> notes = new ArrayList<>(rankedNotes.size());
        for (final RankedNote note : rankedNotes) {
            cancellation.checkCancelled();
            notes.add(note.diagnostic());
        }
        final PendingChange change = new PendingChange(XiniWriteRequest.Kind.REMOVE, path, null, targets, null,
                comments, notes, entry.isSecret());
        return PlanResult.planned(change, notes);
    }

    /**
     * Plans replacement of a computed expression without cancellation.
     *
     * @param path non-root computed key path
     * @param value replacement model value
     * @param log current pending changes
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if the path is root or does not name a computed non-symbol value
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     */
    @NotNull
    public PlanResult planReplaceScript(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                        @NotNull final ChangeLog log) {
        return this.planReplaceScript(path, value, log, Cancellation.NONE);
    }

    /**
     * Plans replacement of a computed expression with cooperative cancellation.
     *
     * @param path non-root computed key path
     * @param value replacement model value
     * @param log current pending changes
     * @param cancellation cooperative token
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if the path is root or does not name a computed non-symbol value
     * @throws IllegalStateException if model and syntax no longer correspond
     * @throws RuntimeException if the host policy cannot decide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public PlanResult planReplaceScript(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                        @NotNull final ChangeLog log, @NotNull final Cancellation cancellation) {
        requirePath(path);
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final KeyFacts entry = this.keyFacts(path, cancellation);
        if (entry == null) {
            throw new IllegalArgumentException("path does not name a computed value: " + Bounded.path(path.toString()));
        }
        final Declaration declaration = entry.winner();
        final FileEntries entries = this.fileEntries(declaration.resource());
        if (!(declaration.value() instanceof XiniValue.Script) || entries.symbolReference(declaration) != null) {
            throw new IllegalArgumentException("path does not name a computed value: " + Bounded.path(path.toString()));
        }
        final ModifierSet modifiers = entry.modifiers();
        if (modifiers.contains(XiniModifier.READ_ONLY)) {
            return this.readOnlyRefusal(path, declaration.keySpan(), modifiers);
        }
        final XiniValue revealed = ValueAgreement.reveal(value);
        final XiniType expected = entry.declaredType();
        final XiniValue rendered;
        if (expected != null) {
            if (!this.isCompatible(path, revealed, expected)) {
                return this.typeRefusal(path, expected, revealed, entry.declaredType() != null,
                        declaration.valueSpan(), declaration.keySpan());
            }
            final XiniConversion.Outcome conversion = SecretPayloads.convert(revealed, expected);
            if (!(conversion instanceof final XiniConversion.Converted converted)) {
                return this.typeRefusal(path, expected, revealed, entry.declaredType() != null,
                        declaration.valueSpan(), declaration.keySpan());
            }
            rendered = convertedValue(converted.value(), expected, false, cancellation);
        } else {
            if (!UntypedDecimals.fit(revealed)) {
                return undeclaredNumberRefusal(path, revealed.type(), declaration.keySpan());
            }
            rendered = undeclaredValue(revealed, cancellation);
        }
        if (modifiers.contains(XiniModifier.VOLATILE)) {
            return PlanResult.withoutChange(PlanResult.Outcome.VOLATILE, path,
                    XiniWritability.VOLATILE_ONLY, List.of());
        }
        final XiniWritability source = this.sourceVerdict(declaration.resource());
        if (source == XiniWritability.SOURCE_IS_RESOURCE) {
            return this.notWritable(path, declaration.resource(), source, declaration.keySpan());
        }
        final XiniFileImage image = this.image(declaration.resource());
        final PlannedRequest request = this.request(XiniWriteRequest.Kind.REPLACE_SCRIPT, path, image,
                List.of(image), image, modifiers.asSet(), cancellation);
        final DecisionTarget selected = this.applyPolicy(request, declaration.resource(), false, true, modifiers, path);
        if (selected.failure() != null) {
            return selected.failure();
        }
        final ResourceId target = Objects.requireNonNull(selected.resource(), "selected resource");
        final XiniWritability targetVerdict = this.sourceVerdict(target);
        if (targetVerdict != XiniWritability.WRITABLE) {
            return this.notWritable(path, target, targetVerdict, declaration.keySpan());
        }
        if (!target.equals(declaration.resource())) {
            return this.planRenderedInsertion(XiniWriteRequest.Kind.REPLACE_SCRIPT, path, value, rendered,
                    entry.isSecret(), modifiers, this.image(target), entry.declaredType(), log, cancellation);
        }
        final XiniDocument document = this.document(target);
        final Spelling spelling = LiteralRespeller.respell(null, rendered,
                XiniLanguage.of(document.level(), document.options()), entry.declaredType(),
                this.typesFor(path, rendered), cancellation);
        if (!spelling.isRepresentable()) {
            return this.spellingRefusal(path, document, target, rendered, cancellation);
        }
        if (!image.charset().newEncoder().canEncode(spelling.text())) {
            return this.unencodable(path, image, declaration.valueSpan(), declaration.keySpan());
        }
        final boolean conditional = this.activeItems(target).isConditional(declaration.span().start());
        final List<Diagnostic> notes = new ArrayList<>();
        this.addCommonNotes(notes, path, modifiers, declaration.keySpan(), conditional);
        final XiniValue stored = secretValue(rendered, entry.isSecret() || value instanceof XiniValue.Secret);
        final WriteTarget writeTarget = WriteTarget.definition(target,
                this.anchorOf(document, declaration, cancellation), declaration.line(), conditional);
        final PendingChange change = new PendingChange(XiniWriteRequest.Kind.REPLACE_SCRIPT, path, stored,
                List.of(writeTarget), spelling.text(), null, notes,
                entry.isSecret() || value instanceof XiniValue.Secret);
        return PlanResult.planned(change, notes);
    }

    /**
     * Returns the set verdict a type-fitting value would receive without cancellation.
     *
     * @param path non-root key path
     * @return effective writability verdict
     * @throws NullPointerException if {@code path} is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws RuntimeException if the host policy cannot decide
     */
    @NotNull
    public XiniWritability writability(@NotNull final XiniPath path) {
        return this.writability(path, Cancellation.NONE);
    }

    /**
     * Returns the set verdict a type-fitting value would receive with cancellation.
     *
     * @param path non-root key path
     * @param cancellation cooperative token
     * @return effective writability verdict
     * @throws NullPointerException if an argument is {@code null} or the policy returns {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws RuntimeException if the host policy cannot decide
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public XiniWritability writability(@NotNull final XiniPath path,
                                       @NotNull final Cancellation cancellation) {
        requirePath(path);
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (this.scriptItems.contains(path)) {
            return XiniWritability.COMPUTED;
        }
        final KeyFacts entry = this.keyFacts(path, cancellation);
        if (entry == null) {
            final SectionFacts facts = this.sectionFacts(
                    Objects.requireNonNull(path.parent(), "path.parent"), cancellation);
            if (facts.modifiers().contains(XiniModifier.READ_ONLY)) {
                return XiniWritability.READ_ONLY;
            }
            if (facts.modifiers().contains(XiniModifier.VOLATILE)) {
                return XiniWritability.VOLATILE_ONLY;
            }
            final TargetChoice choice = this.defaultInsertionTarget(
                    Objects.requireNonNull(path.parent(), "path.parent"), null, cancellation);
            final PlannedRequest request = this.request(XiniWriteRequest.Kind.INSERT, path, null, List.of(),
                    choice.target(), facts.modifiers().asSet(), cancellation);
            final XiniWriteDecision decision = Objects.requireNonNull(
                    this.policy.decide(request), "policy returned null");
            if (decision.kind() == XiniWriteDecision.Kind.REFUSE) {
                return XiniWritability.REFUSED_BY_POLICY;
            }
            final XiniFileImage target = decision.kind() == XiniWriteDecision.Kind.WRITE_TO
                    ? decision.target() : choice.target();
            if (target == null || this.graph.rank(target.resource()) < 0) {
                return target == null ? this.sourceVerdict(this.graph.rootResource())
                        : XiniWritability.REFUSED_BY_POLICY;
            }
            return this.insertionVerdict(path, target.resource());
        }
        final ModifierSet modifiers = entry.modifiers();
        if (modifiers.contains(XiniModifier.READ_ONLY)) {
            return XiniWritability.READ_ONLY;
        }
        if (modifiers.contains(XiniModifier.VOLATILE)) {
            return XiniWritability.VOLATILE_ONLY;
        }
        final Declaration declaration = entry.winner();
        final FileEntries entries = this.fileEntries(declaration.resource());
        if (isComputed(entries, declaration)) {
            return XiniWritability.COMPUTED;
        }
        final XiniWritability source = this.sourceVerdict(declaration.resource());
        if (source == XiniWritability.SOURCE_IS_RESOURCE) {
            return source;
        }
        final XiniFileImage image = this.image(declaration.resource());
        final PlannedRequest request = this.request(XiniWriteRequest.Kind.UPDATE, path, image, List.of(image), image,
                modifiers.asSet(), cancellation);
        final DecisionTarget selected = this.applyPolicy(request, declaration.resource(), false, false,
                modifiers, path);
        if (selected.failure() != null) {
            return selected.failure().writability();
        }
        final ResourceId target = Objects.requireNonNull(selected.resource(), "selected resource");
        return target.equals(declaration.resource()) ? this.sourceVerdict(target) : this.insertionVerdict(path, target);
    }

    /**
     * Reports whether a value stored under a path must be masked in every untyped view.
     *
     * <p>A defined key is secret when its effective modifiers say so. A path no file defines is secret inside a secret
     * section. When an INI file takes part in the load, names are compared as its profile compares them, because the
     * loader protects every spelling an INI file gives to a secret: with {@link XiniProfile#WINDOWS} the paths
     * {@code NET.PassWord} and {@code Net.password} have one secrecy. The answer holds for the path in every file of
     * the load, so a key that goes to an XINI file can be masked although its exact name there is public.
     *
     * @param path non-root key path, defined or new
     * @return whether the path names a secret
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     */
    public boolean isSecret(@NotNull final XiniPath path) {
        requirePath(path);
        return this.isSecret(path, Cancellation.NONE);
    }

    /**
     * Reports whether a path names a secret, with cancellation.
     *
     * @param path checked non-root key path
     * @param cancellation cooperative token
     * @return whether the path names a secret
     */
    private boolean isSecret(@NotNull final XiniPath path, @NotNull final Cancellation cancellation) {
        final KeyFacts facts = this.keyFacts(path, cancellation);
        return facts != null && facts.isSecret()
                || this.sectionFacts(Objects.requireNonNull(path.parent(), "path.parent"), cancellation).modifiers()
                        .contains(XiniModifier.SECRET)
                || this.namesSecret(path, cancellation);
    }

    /**
     * Returns loaded file images in root-first and descending-precedence order.
     *
     * @return immutable file list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<XiniFileImage> files() {
        return this.files;
    }

    /**
     * Plans an update to one defined key.
     *
     * @param path requested path
     * @param value requested value
     * @param log current pending changes
     * @param entry facts of the defined key
     * @param cancellation cooperative token
     * @return complete result
     */
    @NotNull
    private PlanResult planUpdate(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                  @NotNull final ChangeLog log, @NotNull final KeyFacts entry,
                                  @NotNull final Cancellation cancellation) {
        final Declaration winner = entry.winner();
        final XiniDocument document = this.document(winner.resource());
        final FileEntries entries = this.fileEntries(winner.resource());
        final Declaration declaration = sourceDeclaration(entries, winner);
        final Span valueSpan = declaration.valueSpan();
        final String oldText = valueSpan == null ? null
                : document.image().text().asString().substring(valueSpan.start(), valueSpan.end());
        final ModifierSet modifiers = entry.modifiers();
        if (modifiers.contains(XiniModifier.READ_ONLY)) {
            return this.readOnlyRefusal(path, declaration.keySpan(), modifiers);
        }
        final XiniValue revealed = ValueAgreement.reveal(value);
        final XiniType expected = this.keyType(entry, declaration, document);
        final XiniValue rendered;
        if (expected != null) {
            if (!this.isCompatible(path, revealed, expected)) {
                return this.typeRefusal(path, expected, revealed, entry.declaredType() != null,
                        declaration.valueSpan(), declaration.keySpan());
            }
            final XiniConversion.Outcome conversion = SecretPayloads.convert(revealed, expected);
            if (!(conversion instanceof final XiniConversion.Converted converted)
                    || (entry.declaredType() == null && !UntypedDecimals.fit(revealed))) {
                return this.typeRefusal(path, expected, revealed, entry.declaredType() != null,
                        declaration.valueSpan(), declaration.keySpan());
            }
            rendered = convertedValue(converted.value(), expected,
                    entry.declaredType() == null && UntypedDecimals.isDecimal(revealed.type()), cancellation);
        } else if (document.level() == XiniLevel.INI) {
            rendered = revealed;
        } else {
            if (!UntypedDecimals.fit(revealed)) {
                return undeclaredNumberRefusal(path, revealed.type(), declaration.keySpan());
            }
            rendered = undeclaredValue(revealed, cancellation);
        }
        if (modifiers.contains(XiniModifier.VOLATILE)) {
            return PlanResult.withoutChange(PlanResult.Outcome.VOLATILE, path,
                    XiniWritability.VOLATILE_ONLY, List.of());
        }
        final PendingChange pending = log.find(path);
        if (isComputed(entries, declaration)
                && (pending == null || pending.kind() != XiniWriteRequest.Kind.REPLACE_SCRIPT)) {
            final Diagnostic problem = Diagnostic.builder(XiniWriteCodes.NOT_SETTABLE,
                            XiniWriteCodes.NOT_SETTABLE.message(pathArgs(path, "form", "a computed value")))
                    .primary(declaration.keySpan(), "computed value")
                    .help("call `replaceScript` to replace the script by a value")
                    .build();
            return refused(path, XiniWritability.COMPUTED, problem);
        }
        if (pending != null && (pending.kind() == XiniWriteRequest.Kind.UPDATE
                || pending.kind() == XiniWriteRequest.Kind.REPLACE_SCRIPT)
                && pending.value() != null && ValueAgreement.same(revealed, pending.value(), expected,
                document.level())) {
            return PlanResult.withoutChange(PlanResult.Outcome.UNCHANGED, path,
                    XiniWritability.WRITABLE, List.of());
        }
        final XiniValue loaded = entry.value();
        final boolean matchesLoaded = document.level() == XiniLevel.INI && !(revealed instanceof XiniValue.Quantity)
                ? this.sameIniText(revealed, oldText, document, cancellation)
                : loaded != null && ValueAgreement.same(revealed, loaded, expected, document.level());
        if (matchesLoaded) {
            final PlanResult.Outcome outcome = pending == null
                    ? PlanResult.Outcome.UNCHANGED : PlanResult.Outcome.REVERTED;
            return PlanResult.withoutChange(outcome, path, XiniWritability.WRITABLE, List.of());
        }
        final XiniWritability source = this.sourceVerdict(winner.resource());
        if (source == XiniWritability.SOURCE_IS_RESOURCE) {
            return this.notWritable(path, winner.resource(), source, declaration.keySpan());
        }
        final XiniFileImage defining = this.image(winner.resource());
        final PlannedRequest request = this.request(XiniWriteRequest.Kind.UPDATE, path, defining,
                List.of(defining), defining, modifiers.asSet(), cancellation);
        final DecisionTarget selected = this.applyPolicy(request, winner.resource(), false,
                false, modifiers, path);
        if (selected.failure() != null) {
            return selected.failure();
        }
        final ResourceId target = Objects.requireNonNull(selected.resource(), "selected resource");
        final XiniWritability targetVerdict = this.sourceVerdict(target);
        if (targetVerdict != XiniWritability.WRITABLE) {
            return this.notWritable(path, target, targetVerdict, declaration.keySpan());
        }
        if (!target.equals(winner.resource())) {
            return this.planRenderedInsertion(XiniWriteRequest.Kind.UPDATE, path, value, rendered,
                    entry.isSecret(), modifiers, this.image(target), entry.declaredType(), log, cancellation);
        }
        final XiniValue written = ValueAgreement.iniTextValue(document.level(), rendered);
        // At INI level a number is written as text; the text would not conform to the number type it is later read as.
        final XiniType spellingType = document.level() == XiniLevel.INI && written instanceof XiniValue.Text
                ? null : entry.declaredType();
        final Spelling spelling = LiteralRespeller.respell(oldText, written,
                XiniLanguage.of(document.level(), document.options()), spellingType, this.typesFor(path, written),
                cancellation);
        if (!spelling.isRepresentable()) {
            return this.spellingRefusal(path, document, target, rendered, cancellation);
        }
        final XiniFileImage image = this.image(target);
        if (!image.charset().newEncoder().canEncode(spelling.text())) {
            return this.unencodable(path, image, valueSpan, declaration.keySpan());
        }
        final boolean conditional = this.activeItems(target).isConditional(declaration.span().start());
        final List<Diagnostic> notes = new ArrayList<>();
        this.addCommonNotes(notes, path, modifiers, declaration.keySpan(), conditional);
        final WriteTarget writeTarget = WriteTarget.definition(target,
                this.anchorOf(document, declaration, cancellation), declaration.line(), conditional);
        final boolean secret = entry.isSecret() || value instanceof XiniValue.Secret;
        final PendingChange change = new PendingChange(XiniWriteRequest.Kind.UPDATE, path,
                secretValue(rendered, secret), List.of(writeTarget), spelling.text(), null, notes, secret);
        return PlanResult.planned(change, notes);
    }

    /**
     * Plans insertion for an absent path through target selection and policy.
     *
     * @param path requested path
     * @param value requested value
     * @param log current pending changes
     * @param into explicit target or {@code null}
     * @param cancellation cooperative token
     * @return complete result
     */
    @NotNull
    private PlanResult planInsertion(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                     @NotNull final ChangeLog log, @Nullable final XiniFileImage into,
                                     @NotNull final Cancellation cancellation) {
        final XiniPath section = Objects.requireNonNull(path.parent(), "path.parent");
        final SectionFacts facts = this.sectionFacts(section, cancellation);
        if (facts.modifiers().contains(XiniModifier.READ_ONLY)) {
            return this.readOnlyRefusal(path, facts.readOnlySite(), facts.modifiers());
        }
        if (facts.modifiers().contains(XiniModifier.VOLATILE)) {
            return PlanResult.withoutChange(PlanResult.Outcome.VOLATILE, path,
                    XiniWritability.VOLATILE_ONLY, List.of());
        }
        final XiniValue revealed = ValueAgreement.reveal(value);
        final PendingChange pending = log.find(path);
        if (pending != null && pending.kind() == XiniWriteRequest.Kind.INSERT && pending.value() != null) {
            final XiniLevel level = this.document(pending.targets().getFirst().file()).level();
            final XiniValue again = level == XiniLevel.INI || !UntypedDecimals.fit(revealed)
                    ? revealed : undeclaredValue(revealed, cancellation);
            if (ValueAgreement.same(again, pending.value(), null, level)) {
                return PlanResult.withoutChange(PlanResult.Outcome.UNCHANGED, path,
                        XiniWritability.WRITABLE, List.of());
            }
        }
        if (into != null && this.graph.rank(into.resource()) < 0) {
            return this.outsideGraph(path, into.resource());
        }
        final TargetChoice choice = this.defaultInsertionTarget(section, into, cancellation);
        final PlannedRequest request = this.request(XiniWriteRequest.Kind.INSERT, path, null, List.of(),
                choice.target(), facts.modifiers().asSet(), cancellation);
        final XiniWriteDecision decision = Objects.requireNonNull(this.policy.decide(request), "policy returned null");
        if (decision.kind() == XiniWriteDecision.Kind.REFUSE) {
            return this.policyRefusal(path, Objects.requireNonNull(decision.reason(), "decision reason"));
        }
        final XiniFileImage target;
        if (decision.kind() == XiniWriteDecision.Kind.WRITE_TO) {
            final ResourceId targetResource = Objects.requireNonNull(decision.target(), "decision target").resource();
            if (this.graph.rank(targetResource) < 0) {
                return this.outsideGraph(path, targetResource);
            }
            target = this.image(targetResource);
        } else {
            target = choice.target();
        }
        if (target == null) {
            final ResourceId root = this.graph.rootResource();
            return this.notWritable(path, root, this.sourceVerdict(root), null);
        }
        final XiniWritability source = this.sourceVerdict(target.resource());
        if (source != XiniWritability.WRITABLE) {
            return this.notWritable(path, target.resource(), source, null);
        }
        final SectionDeclaration sealing = this.finalSectionSealing(section, target.resource(), cancellation);
        if (sealing != null) {
            return this.policyRefusal(path, "a final section cannot be defined from a higher-ranked file");
        }
        return this.planRenderedInsertion(XiniWriteRequest.Kind.INSERT, path, value, value,
                facts.modifiers().contains(XiniModifier.SECRET) || this.namesSecret(path, cancellation),
                facts.modifiers(), target, null, log, cancellation);
    }

    /**
     * Renders and validates an insertion target for a new or overriding definition.
     *
     * <p>A unit literal is a quantity only under a type. A path that already has one keeps it in every file, so an
     * overriding line is written bare; repeating the type there would name whatever the target file declares under that
     * name. A path without a type gets an annotation the target file can resolve, for a quantity as for a list or map
     * of quantities.
     *
     * @param kind insert, update, or script replacement; redirected script replacements gain {@code override}
     * @param path changed path
     * @param value requested value retained by the pending change
     * @param renderedValue type-converted value rendered into source text
     * @param inheritedSecret whether modifiers classify the path as secret
     * @param modifiers effective key or section modifiers
     * @param target selected writable target
     * @param pathType type the path is declared with, or {@code null} for a new or untyped path
     * @param log current pending changes
     * @param cancellation cooperative token
     * @return complete result
     * @throws IllegalStateException if a normalized XINI path cannot be rendered and read back unchanged
     */
    @NotNull
    private PlanResult planRenderedInsertion(@NotNull final XiniWriteRequest.Kind kind,
                                             @NotNull final XiniPath path, @NotNull final XiniValue value,
                                             @NotNull final XiniValue renderedValue, final boolean inheritedSecret,
                                             @NotNull final ModifierSet modifiers, @NotNull final XiniFileImage target,
                                             @Nullable final XiniType pathType, @NotNull final ChangeLog log,
                                             @NotNull final Cancellation cancellation) {
        if (this.definesKey(path, target.resource())) {
            return this.policyRefusal(path, "the target file already has a definition of the key that takes no effect");
        }
        final XiniDocument document = this.document(target.resource());
        final XiniPath section = Objects.requireNonNull(path.parent(), "path.parent");
        final Placement.Choice placement = this.placement(document, section, cancellation);
        if (placement == null) {
            return this.iniTextRefusal(path, target.resource(), "the generated entry would read differently");
        }
        final int offset = placement.offset(document.syntax());
        final LineStyle style = StyleInference.forInsertion(placement.container(), offset,
                target.lineEnding(), this.styleFallback(document, cancellation), cancellation);
        final XiniValue requested = ValueAgreement.reveal(renderedValue);
        final boolean undeclared = document.level() != XiniLevel.INI && pathType == null;
        if (undeclared && !UntypedDecimals.fit(requested)) {
            return undeclaredNumberRefusal(path, requested.type(), null);
        }
        final XiniValue revealed = undeclared ? undeclaredValue(requested, cancellation) : requested;
        final XiniType quantityType = quantityLeaf(revealed.type());
        if (document.level() == XiniLevel.INI && quantityType != null && pathType == null) {
            return this.iniTextRefusal(path, target.resource(), "quantities require XINI type annotations");
        }
        if (kind == XiniWriteRequest.Kind.REPLACE_SCRIPT && document.level() == XiniLevel.INI) {
            return this.iniTextRefusal(path, target.resource(), "a script override requires the override modifier");
        }
        final String quantityAnnotation;
        final XiniType spellingType;
        if (quantityType == null) {
            quantityAnnotation = null;
            spellingType = document.level() == XiniLevel.INI ? null : pathType;
        } else if (pathType != null) {
            quantityAnnotation = null;
            spellingType = pathType;
        } else {
            final String name = this.quantityAnnotation(target.resource(), quantityType, cancellation);
            if (name == null) {
                final Arg[] arguments = {
                        Arg.code("file", fileDisplay(target.resource())),
                        Arg.code("type", bounded(quantityType.name(), MAX_FILE_DISPLAY)),
                        Arg.code("path", Bounded.path(path.toString()))
                };
                return refused(path, XiniWritability.WRITABLE,
                        diagnostic(XiniWriteCodes.QUANTITY_TYPE_UNNAMED, arguments, null, null, null));
            }
            quantityAnnotation = TypeSpelling.spell(revealed.type(), ignored -> name,
                    this.hiddenTypes(target.resource()));
            spellingType = revealed.type();
        }
        final Spelling spelling = LiteralRespeller.respell(null,
                ValueAgreement.iniTextValue(document.level(), revealed),
                XiniLanguage.of(document.level(), document.options()), spellingType, this.typesFor(path, revealed),
                cancellation);
        if (!spelling.isRepresentable()) {
            return this.spellingRefusal(path, document, target.resource(), revealed, cancellation);
        }
        String keyText;
        try {
            keyText = ItemNames.key(path.last(), document.level());
        } catch (final IllegalArgumentException spellingFailure) {
            if (document.level() == XiniLevel.INI) {
                return this.iniTextRefusal(path, target.resource(), "the key name is not representable");
            }
            throw new IllegalStateException("a normalized XINI key path is not spellable", spellingFailure);
        }
        if (quantityAnnotation != null) {
            keyText += ": " + quantityAnnotation;
        }
        if (kind == XiniWriteRequest.Kind.REPLACE_SCRIPT) {
            keyText = "override " + keyText;
        }
        final String line = style.entryLine(keyText, spelling.text());
        final String verificationHeader;
        try {
            verificationHeader = section.isRoot() ? readsRootKeysBelowHeader(document) ? "[]" : null
                    : '[' + ItemNames.section(section, document.level(), document.iniSectionSeparator()) + ']';
        } catch (final IllegalArgumentException spellingFailure) {
            if (document.level() == XiniLevel.INI) {
                return this.iniTextRefusal(path, target.resource(), "the section name is not representable");
            }
            throw new IllegalStateException("a normalized XINI section path is not spellable", spellingFailure);
        }
        final String header = placement.newSection() ? verificationHeader : null;
        try {
            if (!ItemNames.readsBack(verificationHeader, line, section, path.last(),
                    XiniLanguage.of(document.level(), document.options()), this.names(document, cancellation),
                    document.iniSectionSeparator(), document.options().limits().maxPathDepth(), cancellation)) {
                if (document.level() == XiniLevel.INI) {
                    return this.iniTextRefusal(path, target.resource(), "the generated entry would read differently");
                }
                throw new IllegalStateException("a generated XINI entry does not read back as its path");
            }
        } catch (final IllegalArgumentException spellingFailure) {
            if (document.level() == XiniLevel.INI) {
                return this.iniTextRefusal(path, target.resource(), "the path is not representable");
            }
            throw new IllegalStateException("a normalized XINI path is not spellable", spellingFailure);
        }
        if (document.level() == XiniLevel.INI && respellsPending(path, target.resource(), log,
                document.options().profile(), cancellation)) {
            return this.iniTextRefusal(path, target.resource(), "the generated entry would read differently");
        }
        if (!target.charset().newEncoder().canEncode(line)
                || (header != null && !target.charset().newEncoder().canEncode(header))) {
            return this.unencodable(path, target, null, null);
        }
        final AnchorId after;
        final InsertionPoint.Kind pointKind;
        if (placement.newSection()) {
            after = null;
            pointKind = InsertionPoint.Kind.NEW_SECTION;
        } else if (placement.after() == null) {
            after = null;
            pointKind = InsertionPoint.Kind.START_OF_BODY;
        } else {
            final SyntaxNode anchorNode = XiniKind.of(placement.after().kind()) == XiniKind.SECTION_HEADER
                    ? Objects.requireNonNull(placement.after().parent(), "section") : placement.after();
            after = Objects.requireNonNull(this.anchorMap(document, cancellation).idOf(anchorNode), "insertion anchor");
            pointKind = InsertionPoint.Kind.AFTER_ITEM;
        }
        final int blanks = placement.newSection() ? StyleInference.blankLinesBeforeNewSection(document.syntax()) : 0;
        final InsertionPoint point = InsertionPoint.of(target.resource(), section, pointKind, after, offset,
                placement.conditional(), header, blanks, target.lineEnding());
        final List<Diagnostic> notes = new ArrayList<>();
        this.addCommonNotes(notes, path, modifiers, null, placement.conditional());
        final boolean secret = inheritedSecret || value instanceof XiniValue.Secret;
        final PendingChange change = new PendingChange(kind, path, secretValue(revealed, secret),
                List.of(WriteTarget.insertion(point)), line, null, notes, secret);
        return PlanResult.planned(change, notes);
    }

    /**
     * Finds the default insertion target before policy redirection.
     *
     * <p>An explicit target supplies only a loaded resource identity. The returned image always comes from the source
     * graph, preserving its charset and line-ending facts rather than accepting caller-provided image metadata.
     *
     * @param section target parent section
     * @param into explicit target, or {@code null}
     * @param cancellation cooperative token
     * @return selected target and whether it was explicit
     */
    @NotNull
    private TargetChoice defaultInsertionTarget(@NotNull final XiniPath section,
                                                @Nullable final XiniFileImage into,
                                                @NotNull final Cancellation cancellation) {
        if (into != null) {
            return new TargetChoice(this.image(into.resource()), true);
        }
        if (!section.isRoot()) {
            for (int rank = this.graph.documents().size() - 1; rank >= 0; rank--) {
                cancellation.checkCancelled();
                final XiniDocument document = this.graph.documents().get(rank);
                final ResourceId resource = Objects.requireNonNull(document.image(), "loaded image").resource();
                boolean hasSection = false;
                for (final SectionDeclaration declaration : this.fileEntries(resource).sections()) {
                    cancellation.checkCancelled();
                    if (declaration.path().equals(section)) {
                        hasSection = true;
                        break;
                    }
                }
                if (hasSection && this.sourceVerdict(resource) == XiniWritability.WRITABLE) {
                    return new TargetChoice(this.image(resource), false);
                }
            }
        }
        final ResourceId root = this.graph.rootResource();
        return new TargetChoice(this.sourceVerdict(root) == XiniWritability.WRITABLE ? this.image(root) : null, false);
    }

    /**
     * Chooses syntax placement in one selected target.
     *
     * @param document target document
     * @param section requested parent section
     * @param cancellation cooperative token
     * @return selected placement, or {@code null} when the document has no place for a root key
     */
    @Nullable
    private Placement.Choice placement(@NotNull final XiniDocument document, @NotNull final XiniPath section,
                                       @NotNull final Cancellation cancellation) {
        final SyntaxNode rootSection = document.syntax().root().child(XiniKind.ROOT_SECTION.kind());
        if (section.isRoot() && readsRootKeysBelowHeader(document)) {
            final DocumentNames names = this.names(document, cancellation);
            for (final SectionView candidate : document.view().sections()) {
                cancellation.checkCancelled();
                final XiniPath path = DocumentPaths.section(candidate, document.level(),
                        document.iniSectionSeparator(), document.options().limits().maxPathDepth(), cancellation);
                if (path != null && path.isRoot() && names.defines(candidate)) {
                    return Placement.choose(document.syntax(), null,
                            List.of(new Placement.Candidate(candidate.syntax(), false)), true, cancellation);
                }
            }
            return null;
        }
        if (section.isRoot()) {
            final SyntaxNode root = rootSection == null ? document.syntax().root() : rootSection;
            return Placement.choose(document.syntax(), root, List.of(), true, cancellation);
        }
        final List<Placement.Candidate> candidates = new ArrayList<>();
        final ActiveItems active = this.activeItems(document.image().resource());
        for (final SectionDeclaration declaration : this.fileEntries(document.image().resource()).sections()) {
            cancellation.checkCancelled();
            if (!declaration.path().equals(section)) {
                continue;
            }
            final SyntaxNode node = itemAt(document, declaration.span(), XiniKind.SECTION, cancellation);
            if (node != null) {
                candidates.add(new Placement.Candidate(node, active.isConditional(declaration.span().start())));
            }
        }
        return Placement.choose(document.syntax(), null, candidates, true, cancellation);
    }

    /**
     * Returns whether a document reads root keys only below a header without a name.
     *
     * @param document target document
     * @return whether the document is read by the windows profile
     */
    private static boolean readsRootKeysBelowHeader(@NotNull final XiniDocument document) {
        return document.level() == XiniLevel.INI && document.options().profile() == XiniProfile.WINDOWS;
    }

    /**
     * Applies and validates one policy decision for an existing path.
     *
     * @param request immutable policy request
     * @param definingResource winning definition resource
     * @param removal whether the request removes definitions
     * @param computed whether the winner is computed
     * @param modifiers effective modifiers
     * @param path changed path
     * @return selected target or refusal
     */
    @NotNull
    private DecisionTarget applyPolicy(@NotNull final PlannedRequest request,
                                       @NotNull final ResourceId definingResource, final boolean removal,
                                       final boolean computed, @NotNull final ModifierSet modifiers,
                                       @NotNull final XiniPath path) {
        final XiniWriteDecision decision = Objects.requireNonNull(this.policy.decide(request), "policy returned null");
        if (decision.kind() == XiniWriteDecision.Kind.REFUSE) {
            return new DecisionTarget(null,
                    this.policyRefusal(path, Objects.requireNonNull(decision.reason(), "decision reason")));
        }
        if (decision.kind() == XiniWriteDecision.Kind.PROCEED) {
            return new DecisionTarget(definingResource, null);
        }
        final ResourceId target = Objects.requireNonNull(decision.target(), "decision target").resource();
        if (this.graph.rank(target) < 0) {
            return new DecisionTarget(null, this.outsideGraph(path, target));
        }
        if (target.equals(definingResource)) {
            return new DecisionTarget(target, null);
        }
        if (removal) {
            return new DecisionTarget(null, this.policyRefusal(path, "a removal cannot be redirected"));
        }
        if ((computed || !modifiers.openTargets().isEmpty())
                && !this.isOpenFor(modifiers, definingResource, target)) {
            return new DecisionTarget(null, this.policyRefusal(path,
                    "the definition is not open for redirection to the target"));
        }
        if (modifiers.contains(XiniModifier.FINAL)) {
            return new DecisionTarget(null, this.policyRefusal(path, "a final key cannot be overridden"));
        }
        if (modifiers.contains(XiniModifier.SECRET)) {
            return new DecisionTarget(null, this.policyRefusal(path, "a secret key cannot be overridden"));
        }
        if (this.graph.rank(target) <= this.graph.rank(definingResource)) {
            return new DecisionTarget(null,
                    this.policyRefusal(path, "the target does not have higher precedence than the defining file"));
        }
        final XiniWritability source = this.sourceVerdict(target);
        if (source != XiniWritability.WRITABLE) {
            return new DecisionTarget(null, this.notWritable(path, target, source, null));
        }
        return new DecisionTarget(target, null);
    }

    /**
     * Reports whether an effective {@code open} modifier permits an overriding target.
     *
     * <p>A bare {@code open} permits every target. Restricted module targets compare through the loaded module table;
     * restricted file targets are resolved by the same memoizing resource snapshot and lower-file base that loaded the
     * source graph.
     *
     * @param modifiers effective modifiers of the lower definition
     * @param definingResource resource that writes the {@code open} modifier
     * @param target requested overriding resource
     * @return whether the modifier permits the target
     */
    private boolean isOpenFor(@NotNull final ModifierSet modifiers, @NotNull final ResourceId definingResource,
                              @NotNull final ResourceId target) {
        if (!modifiers.contains(XiniModifier.OPEN)) {
            return false;
        }
        final List<OpenTarget> restrictions = modifiers.openTargets();
        if (restrictions.isEmpty()) {
            return true;
        }
        final XiniLoadOptions options = Objects.requireNonNull(
                this.evaluator.inputOrNull(XiniModelQueries.LOAD_OPTIONS, this.load), "load options");
        final ModuleTable modules = this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load);
        for (final OpenTarget restriction : restrictions) {
            if (restriction.isModule()) {
                if (ModuleName.check(restriction.text()) == null
                        && target.equals(modules.find(ModuleName.of(restriction.text())))) {
                    return true;
                }
            } else {
                final ResourceLookup resolved = options.resources().resolve(restriction.text(), definingResource);
                if (resolved instanceof final ResourceLookup.Found found && target.equals(found.resource())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Builds immutable section modifier facts across active headers and ancestors.
     *
     * @param section requested section
     * @param cancellation cooperative token
     * @return effective modifiers and the first read-only site
     */
    @NotNull
    private SectionFacts sectionFacts(@NotNull final XiniPath section,
                                      @NotNull final Cancellation cancellation) {
        ModifierSet modifiers = ModifierSet.empty();
        for (final SectionDeclaration declaration : this.snapshot.sectionDeclarations()) {
            cancellation.checkCancelled();
            if (section.startsWith(declaration.path())) {
                modifiers = modifiers.union(declaration.modifiers());
            }
        }
        return new SectionFacts(modifiers, modifiers.site(XiniModifier.READ_ONLY));
    }

    /**
     * Reports whether an INI profile gives a path the name of a secret key or places it in a secret section.
     *
     * <p>Two files keep their spellings apart, so the secret is another path of the snapshot. The loader masks every
     * spelling an INI file has, and a change has to be masked before the file is loaded again. The file that receives
     * the key does not matter: a key written to an XINI file overrides an equally spelled key of an INI file. A load
     * without an INI file compares names exactly, which {@link #sectionFacts} and the snapshot already did.
     *
     * @param path path of the key
     * @param cancellation cooperative token
     * @return whether the profile of the load gives the key the name of a secret
     */
    private boolean namesSecret(@NotNull final XiniPath path, @NotNull final Cancellation cancellation) {
        final XiniProfile profile = this.graph.documents().getFirst().options().profile();
        if (profile == XiniProfile.INI_1
                || this.graph.documents().stream().noneMatch(document -> document.level() == XiniLevel.INI)) {
            return false;
        }
        final List<String> name = new ArrayList<>(path.length());
        for (final String segment : path.segments()) {
            name.add(profile.sectionIdentity(segment));
        }
        for (final SectionDeclaration declaration : this.snapshot.sectionDeclarations()) {
            cancellation.checkCancelled();
            if (declaration.modifiers().contains(XiniModifier.SECRET) && declaration.path().length() < name.size()
                    && sameSections(declaration.path(), declaration.path().length(), name, profile)) {
                return true;
            }
        }
        final String key = profile.keyIdentity(path.last());
        for (final ResolvedEntry entry : this.snapshot.entries()) {
            cancellation.checkCancelled();
            if (entry.isSecret() && entry.path().length() == name.size()
                    && key.equals(profile.keyIdentity(entry.path().last()))
                    && sameSections(entry.path(), name.size() - 1, name, profile)) {
                return true;
            }
        }
        return this.graph.documents().stream().anyMatch(document -> document.level() == XiniLevel.XINI
                && this.namesUnreadSecret(document, name, key, profile, cancellation));
    }

    /**
     * Reports whether an XINI file has a secret list or map line of a name that has no entry in the snapshot.
     *
     * <p>A literal that does not fit its type has no value, and its line is found by its exact path only. The paths
     * are therefore taken from the syntax of the file.
     *
     * @param document XINI document to search
     * @param name section identities of the wanted path's segments
     * @param key key identity of the wanted path's last segment
     * @param profile profile that gives a name its identity
     * @param cancellation cooperative token
     * @return whether an unread line of the file declares the name secret
     */
    private boolean namesUnreadSecret(@NotNull final XiniDocument document, @NotNull final List<String> name,
                                      @NotNull final String key, @NotNull final XiniProfile profile,
                                      @NotNull final Cancellation cancellation) {
        final FileEntries entries = this.fileEntries(
                Objects.requireNonNull(document.image(), "loaded image").resource());
        final int maxDepth = document.options().limits().maxPathDepth();
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            cancellation.checkCancelled();
            if (XiniKind.of(node.kind()) != XiniKind.ENTRY) {
                continue;
            }
            final XiniPath relative = DocumentPaths.key(new EntryView(node), XiniLevel.XINI, maxDepth, cancellation);
            if (relative == null || !key.equals(profile.keyIdentity(relative.last()))) {
                continue;
            }
            SyntaxNode owner = node.parent();
            while (owner != null && XiniKind.of(owner.kind()) != XiniKind.SECTION) {
                owner = owner.parent();
            }
            final XiniPath section = owner == null ? XiniPath.root() : DocumentPaths.section(new SectionView(owner),
                    XiniLevel.XINI, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, maxDepth, cancellation);
            if (section == null || section.length() + relative.length() != name.size()) {
                continue;
            }
            final XiniPath path = section.resolve(relative);
            if (sameSections(path, name.size() - 1, name, profile) && entries.findWithheld(path).stream()
                    .anyMatch(line -> line.effectiveModifiers().contains(XiniModifier.SECRET))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares the leading segments of a path with section identities.
     *
     * @param path path whose segments are compared
     * @param count number of leading segments
     * @param identities section identities, at least {@code count} of them
     * @param profile profile that gives a segment its identity
     * @return whether the profile treats all compared segments as the same names
     */
    private static boolean sameSections(@NotNull final XiniPath path, final int count,
                                        @NotNull final List<String> identities, @NotNull final XiniProfile profile) {
        for (int index = 0; index < count; index++) {
            if (!identities.get(index).equals(profile.sectionIdentity(path.segments().get(index)))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a pending insertion of the same file already spells a name of the path differently.
     *
     * <p>A line is checked against the names its file has, and a pending line is not one of them yet. With a profile
     * that merges spellings the file would then read the second line under the name of the first.
     *
     * @param path path of the new line
     * @param target file that receives the line
     * @param log current pending changes
     * @param profile profile of the file
     * @param cancellation cooperative token
     * @return whether a pending line and the new line spell one section or key in two ways
     */
    private static boolean respellsPending(@NotNull final XiniPath path, @NotNull final ResourceId target,
                                           @NotNull final ChangeLog log, @NotNull final XiniProfile profile,
                                           @NotNull final Cancellation cancellation) {
        if (profile == XiniProfile.INI_1 || log.isEmpty()) {
            return false;
        }
        for (final PendingChange change : log.changesFor(target)) {
            cancellation.checkCancelled();
            if (change.targets().stream().anyMatch(item -> item.insertion() != null && item.file().equals(target))
                    && isOtherSpelling(path, change.path(), profile)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether two key paths share a section or key that they spell differently.
     *
     * @param first first key path
     * @param second second key path
     * @param profile profile that gives a name its identity
     * @return whether one shared name has two spellings
     */
    private static boolean isOtherSpelling(@NotNull final XiniPath first, @NotNull final XiniPath second,
                                           @NotNull final XiniProfile profile) {
        final int sections = Math.min(first.length(), second.length()) - 1;
        for (int index = 0; index < sections; index++) {
            final String left = first.segments().get(index);
            final String right = second.segments().get(index);
            if (!profile.sectionIdentity(left).equals(profile.sectionIdentity(right))) {
                return false;
            }
            if (!left.equals(right)) {
                return true;
            }
        }
        return first.length() == second.length() && !first.last().equals(second.last())
                && profile.keyIdentity(first.last()).equals(profile.keyIdentity(second.last()));
    }

    /**
     * Finds an active final section that seals an insertion target from below.
     *
     * <p>A final section permits definitions in its own file and lower-ranked files, but no definition in a file ranked
     * above it. The target is therefore compared to each covering final header rather than to the effective modifiers
     * of the requested path.
     *
     * @param section requested parent section
     * @param targetResource selected insertion resource
     * @param cancellation cooperative token
     * @return sealing header, or {@code null} when the target is legal
     */
    @Nullable
    private SectionDeclaration finalSectionSealing(@NotNull final XiniPath section,
                                                   @NotNull final ResourceId targetResource,
                                                   @NotNull final Cancellation cancellation) {
        final int targetRank = this.graph.rank(targetResource);
        for (final SectionDeclaration declaration : this.snapshot.sectionDeclarations()) {
            cancellation.checkCancelled();
            if (section.startsWith(declaration.path()) && declaration.modifiers().contains(XiniModifier.FINAL)
                    && targetRank > this.graph.rank(declaration.resource())) {
                return declaration;
            }
        }
        return null;
    }

    /**
     * Collects what the files say about one key, including a line whose list or map could not be read.
     *
     * <p>The snapshot has no occurrence for a list or map literal that does not fit the type of its path, so a path
     * without an entry can still be defined in a file. Such a line counts here like any other definition: it wins by
     * its place in the load, and its modifiers apply. It does not win over a lower definition that is final, restricts
     * who may override it, or is computed; there the resolved entry stays the one to change.
     *
     * @param path requested path
     * @param cancellation cooperative token
     * @return facts of the key, or {@code null} when no loaded file defines it publicly
     */
    @Nullable
    private KeyFacts keyFacts(@NotNull final XiniPath path, @NotNull final Cancellation cancellation) {
        final ResolvedEntry entry = this.snapshot.find(path);
        final List<Declaration> occurrences = new ArrayList<>();
        if (entry != null) {
            for (final KeyProvenance item : entry.provenance()) {
                occurrences.add(item.declaration());
            }
        }
        final List<Declaration> unread = this.unreadDefinitions(path, occurrences, cancellation);
        if (unread.isEmpty()) {
            return entry == null ? null : new KeyFacts(entry.winner().declaration(), occurrences, entry.modifiers(),
                    entry.declaredType(), entry.value());
        }
        occurrences.addAll(unread);
        ModifierSet protection = entry == null
                ? this.sectionFacts(Objects.requireNonNull(path.parent(), "path.parent"), cancellation).modifiers()
                        .protective()
                : entry.modifiers().protective();
        for (final Declaration declaration : unread) {
            protection = protection.union(declaration.effectiveModifiers().protective());
        }
        final Declaration last = unread.getLast();
        if (entry != null && !this.wins(last, entry)) {
            return new KeyFacts(entry.winner().declaration(), occurrences, entry.modifiers().union(protection),
                    entry.declaredType(), entry.value());
        }
        final XiniType type = entry == null
                ? this.evaluator.get(XiniModelQueries.DECLARED_TYPE, new KeyRef(this.load, path)).type()
                : entry.declaredType();
        return new KeyFacts(last, occurrences, last.effectiveModifiers().union(protection), type, null);
    }

    /**
     * Finds the public list and map lines of one path that have no occurrence in the snapshot.
     *
     * @param path requested path
     * @param resolved occurrences the snapshot has
     * @param cancellation cooperative token
     * @return value-less declarations in ascending precedence
     */
    @NotNull
    private List<Declaration> unreadDefinitions(@NotNull final XiniPath path,
                                                @NotNull final List<Declaration> resolved,
                                                @NotNull final Cancellation cancellation) {
        final List<Declaration> result = new ArrayList<>();
        for (final XiniDocument document : this.graph.documents()) {
            cancellation.checkCancelled();
            final ResourceId resource = Objects.requireNonNull(document.image(), "loaded image").resource();
            for (final Declaration declaration : this.fileEntries(resource).findWithheld(path)) {
                boolean known = declaration.effectiveModifiers().contains(XiniModifier.LOCAL);
                for (final Declaration occurrence : resolved) {
                    known |= occurrence.resource().equals(resource) && occurrence.ordinal() == declaration.ordinal();
                }
                if (!known) {
                    result.add(declaration);
                }
            }
        }
        return result;
    }

    /**
     * Reports whether an unread line stands above the resolved winner and may replace it.
     *
     * @param unread value-less declaration
     * @param entry resolved entry of the same path
     * @return whether the unread line is the one to change
     */
    private boolean wins(@NotNull final Declaration unread, @NotNull final ResolvedEntry entry) {
        final Declaration winner = entry.winner().declaration();
        final int difference = this.graph.rank(unread.resource()) - this.graph.rank(winner.resource());
        if (difference == 0) {
            return unread.keySpan().start() > winner.keySpan().start();
        }
        return difference > 0 && !entry.modifiers().contains(XiniModifier.FINAL)
                && !entry.modifiers().contains(XiniModifier.OPEN) && !(winner.value() instanceof XiniValue.Script);
    }

    /**
     * Reports whether a file has an active definition of a path, with or without effect on the model.
     *
     * <p>Besides lines without a readable value these are local definitions and definitions refused by a lower file.
     *
     * @param path requested path
     * @param resource graph resource
     * @return whether a further line would define the key twice
     */
    private boolean definesKey(@NotNull final XiniPath path, @NotNull final ResourceId resource) {
        final FileEntries entries = this.fileEntries(resource);
        return !entries.find(path).isEmpty() || !entries.findWithheld(path).isEmpty();
    }

    /**
     * Returns the verdict for writing a new line of one path to a file.
     *
     * @param path requested path
     * @param target graph resource that would get the line
     * @return source verdict, or a policy refusal when the file already defines the key
     */
    @NotNull
    private XiniWritability insertionVerdict(@NotNull final XiniPath path, @NotNull final ResourceId target) {
        final XiniWritability source = this.sourceVerdict(target);
        return source == XiniWritability.WRITABLE && this.definesKey(path, target)
                ? XiniWritability.REFUSED_BY_POLICY : source;
    }

    /**
     * Returns the winner as its file declares it.
     *
     * <p>The snapshot's declaration can carry a value already conformed to the path's type, which the file entries do
     * not recognize. An ordinal is no index into the entries' declaration list, because a list or map of unit literals
     * counts as an ordinal but is withheld from the list; for such a winner the snapshot's declaration is the only one.
     *
     * @param entries file entries of the winner's file
     * @param winner winning declaration of the snapshot
     * @return declaration of the file with the same ordinal, or {@code winner}
     */
    @NotNull
    private static Declaration sourceDeclaration(@NotNull final FileEntries entries,
                                                 @NotNull final Declaration winner) {
        for (final Declaration candidate : entries.find(winner.path())) {
            if (candidate.ordinal() == winner.ordinal()) {
                return candidate;
            }
        }
        return winner;
    }

    /**
     * Finds the quantity type at the innermost element or value position of a type.
     *
     * @param type any value type
     * @return non-optional quantity type, or {@code null} when the type holds no quantities
     */
    @Nullable
    private static XiniType quantityLeaf(@NotNull final XiniType type) {
        final XiniType innermost = UntypedDecimals.innermost(type);
        return innermost.kind() == XiniValueKind.QUANTITY ? innermost : null;
    }

    /**
     * Resolves the key type used for a set operation.
     *
     * @param entry facts of the defined key
     * @param declaration winning declaration
     * @param document defining document
     * @return declared or inferred type, or {@code null}
     */
    @Nullable
    private XiniType keyType(@NotNull final KeyFacts entry, @NotNull final Declaration declaration,
                             @NotNull final XiniDocument document) {
        if (entry.declaredType() != null) {
            return entry.declaredType();
        }
        if (document.level() != XiniLevel.XINI || declaration.value() == null
                || declaration.value() instanceof XiniValue.Script) {
            return null;
        }
        return declaration.value().type();
    }

    /**
     * Reports whether an exact declaration is a non-symbol computed value.
     *
     * @param entries owning file entries
     * @param declaration exact active declaration
     * @return whether ordinary set must be refused
     */
    private static boolean isComputed(@NotNull final FileEntries entries,
                                      @NotNull final Declaration declaration) {
        return declaration.value() instanceof XiniValue.Script && entries.symbolReference(declaration) == null;
    }

    /**
     * Reports whether a value may be converted for a key.
     *
     * <p>A file states a value of a declared enumeration as the bare name of a variant without values. A key takes
     * exactly these values, also when it is volatile, so that a reload never meets a value the file could not hold.
     *
     * @param path path of the key
     * @param value revealed requested value
     * @param expected declared or inferred key type
     * @return whether the value may be converted for this key
     */
    private boolean isCompatible(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                 @NotNull final XiniType expected) {
        if (!(value instanceof final XiniValue.Struct variant)) {
            return hasCompatibleKind(value, expected);
        }
        if (!variant.fields().isEmpty() || !variant.type().equals(expected.nonOptional())) {
            return false;
        }
        final List<String> variants = this.typesFor(path, value).enumVariants(variant.type().name());
        return variants != null && variants.contains(variant.variant());
    }

    /**
     * Returns the resolver that knows the enumeration of a value for one key.
     *
     * <p>The name of a type belongs to the file that declares it: the file of the annotation, or the module the
     * annotation names.
     *
     * @param path path of the key
     * @param value revealed value to write
     * @return resolver of the declaring file for a variant, otherwise {@link TypeResolver#NONE}
     */
    @NotNull
    private TypeResolver typesFor(@NotNull final XiniPath path, @NotNull final XiniValue value) {
        if (!(value instanceof XiniValue.Struct)) {
            return TypeResolver.NONE;
        }
        final Declaration site = this.evaluator.get(XiniModelQueries.DECLARED_TYPE,
                new KeyRef(this.load, path)).site();
        final TypeRef annotation = site == null ? null : site.typeRef();
        if (annotation == null) {
            return TypeResolver.NONE;
        }
        final String module = annotation.module();
        final ResourceId origin = module == null ? site.resource()
                : this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load).find(ModuleName.of(module));
        final TypeResolver types = origin == null ? null
                : this.evaluator.inputOrNull(XiniModelQueries.TYPE_RESOLVER, new FileKey(this.load, origin));
        return types == null ? TypeResolver.NONE : types;
    }

    /**
     * Reports whether conversion starts from a key-compatible XINI kind.
     *
     * <p>The conversion API deliberately provides a string view for every data value. Planning is stricter: text does
     * not absorb another kind, and quantities remain nominal. Numeric kinds reach conversion so it can enforce the
     * permitted exact widenings.
     *
     * @param value revealed requested value
     * @param expected declared or inferred key type
     * @return whether the value may be converted for this key
     */
    private static boolean hasCompatibleKind(@NotNull final XiniValue value, @NotNull final XiniType expected) {
        final Deque<XiniValue> values = new ArrayDeque<>();
        final Deque<XiniType> types = new ArrayDeque<>();
        values.push(value);
        types.push(expected);
        while (!values.isEmpty()) {
            final XiniValue currentValue = values.pop();
            final XiniType currentType = types.pop().nonOptional();
            if (!hasCompatibleScalarKind(currentValue.kind(), currentType.kind())) {
                return false;
            }
            if (currentType.kind() == XiniValueKind.LIST) {
                if (!(currentValue instanceof final XiniValue.ListValue list)) {
                    return false;
                }
                final XiniType elementType = Objects.requireNonNull(currentType.elementType(), "element type");
                for (int index = list.elements().size() - 1; index >= 0; index--) {
                    values.push(list.elements().get(index));
                    types.push(elementType);
                }
            } else if (currentType.kind() == XiniValueKind.MAP) {
                if (!(currentValue instanceof final XiniValue.MapValue map)) {
                    return false;
                }
                final XiniType valueType = Objects.requireNonNull(currentType.valueType(), "map value type");
                final List<XiniValue> mapValues = List.copyOf(map.entries().values());
                for (int index = mapValues.size() - 1; index >= 0; index--) {
                    values.push(mapValues.get(index));
                    types.push(valueType);
                }
            }
        }
        return true;
    }

    /**
     * Reports whether two scalar kinds can begin an exact conversion.
     *
     * <p>Composite kinds are equal only at their container level. Their children are visited separately by
     * {@link #hasCompatibleKind(XiniValue, XiniType)}, so the conversion API cannot silently use a nested string view.
     *
     * @param actualKind requested value kind
     * @param expectedKind declared or inferred type kind
     * @return whether conversion may consider the scalar pair
     */
    private static boolean hasCompatibleScalarKind(@NotNull final XiniValueKind actualKind,
                                                   @NotNull final XiniValueKind expectedKind) {
        if (expectedKind == XiniValueKind.QUANTITY || actualKind == XiniValueKind.QUANTITY) {
            return expectedKind == actualKind;
        }
        if (expectedKind == actualKind) {
            return true;
        }
        return isNumericKind(expectedKind) && isNumericKind(actualKind);
    }

    /**
     * Reports whether one XINI kind belongs to the numeric widening family.
     *
     * @param kind inspected value kind
     * @return whether conversion may consider numeric widening
     */
    private static boolean isNumericKind(@NotNull final XiniValueKind kind) {
        return kind == XiniValueKind.INTEGER || kind == XiniValueKind.FLOAT || kind == XiniValueKind.DECIMAL;
    }

    /**
     * Rebuilds a successful conversion as an iteratively constructed model value.
     *
     * <p>The returned value has the requested concrete type at every level, so literal read-back compares the converted
     * value rather than the caller's original numeric width. Conversion has already validated every carrier.
     *
     * @param carrier successful conversion carrier
     * @param type requested type
     * @param adaptable whether a floating-point number stands for the text of its literal, as a loaded one does
     * @param cancellation cooperative token
     * @return source-free value with the requested concrete type
     * @throws IllegalStateException if a successful conversion carries an incompatible value
     */
    @NotNull
    private static XiniValue convertedValue(@NotNull final Object carrier, @NotNull final XiniType type,
                                            final boolean adaptable, @NotNull final Cancellation cancellation) {
        final Deque<Object> carriers = new ArrayDeque<>();
        final Deque<XiniType> types = new ArrayDeque<>();
        final Deque<Boolean> expanded = new ArrayDeque<>();
        final Deque<XiniValue> values = new ArrayDeque<>();
        carriers.push(carrier);
        types.push(type.nonOptional());
        expanded.push(false);
        while (!carriers.isEmpty()) {
            cancellation.checkCancelled();
            final Object currentCarrier = carriers.pop();
            final XiniType currentType = types.pop();
            final boolean currentExpanded = expanded.pop();
            if (currentType.kind() == XiniValueKind.LIST) {
                if (!(currentCarrier instanceof final List<?> list)) {
                    throw new IllegalStateException("a converted list has an incompatible carrier");
                }
                if (!currentExpanded) {
                    carriers.push(currentCarrier);
                    types.push(currentType);
                    expanded.push(true);
                    final XiniType elementType = Objects.requireNonNull(currentType.elementType(), "element type");
                    for (int index = list.size() - 1; index >= 0; index--) {
                        cancellation.checkCancelled();
                        carriers.push(Objects.requireNonNull(list.get(index), "converted list element"));
                        types.push(elementType);
                        expanded.push(false);
                    }
                } else {
                    final List<XiniValue> elements = new ArrayList<>(list.size());
                    for (int index = 0; index < list.size(); index++) {
                        cancellation.checkCancelled();
                        elements.add(values.pop());
                    }
                    Collections.reverse(elements);
                    values.push(new XiniValue.ListValue(elements, currentType, null));
                }
            } else if (currentType.kind() == XiniValueKind.MAP) {
                if (!(currentCarrier instanceof final Map<?, ?> map)) {
                    throw new IllegalStateException("a converted map has an incompatible carrier");
                }
                if (!currentExpanded) {
                    carriers.push(currentCarrier);
                    types.push(currentType);
                    expanded.push(true);
                    final XiniType valueType = Objects.requireNonNull(currentType.valueType(), "map value type");
                    final List<?> entries = List.copyOf(map.entrySet());
                    for (int index = entries.size() - 1; index >= 0; index--) {
                        cancellation.checkCancelled();
                        final Map.Entry<?, ?> entry = (Map.Entry<?, ?>) entries.get(index);
                        carriers.push(Objects.requireNonNull(entry.getValue(), "converted map value"));
                        types.push(valueType);
                        expanded.push(false);
                    }
                } else {
                    final List<?> entries = List.copyOf(map.entrySet());
                    final List<XiniValue> children = new ArrayList<>(entries.size());
                    for (int index = 0; index < entries.size(); index++) {
                        cancellation.checkCancelled();
                        children.add(values.pop());
                    }
                    Collections.reverse(children);
                    final Map<String, XiniValue> output = new LinkedHashMap<>();
                    for (int index = 0; index < entries.size(); index++) {
                        cancellation.checkCancelled();
                        final Map.Entry<?, ?> entry = (Map.Entry<?, ?>) entries.get(index);
                        output.put((String) entry.getKey(), children.get(index));
                    }
                    values.push(new XiniValue.MapValue(output, currentType, null));
                }
            } else {
                values.push(convertedScalar(currentCarrier, currentType, adaptable));
            }
        }
        if (values.size() != 1) {
            throw new IllegalStateException("a converted value produced an invalid result stack");
        }
        return values.pop();
    }

    /**
     * Returns the value a XINI key without a declared type reads back for a requested value.
     *
     * <p>A decimal is a {@code double} there. Without a declared type nothing else changes.
     *
     * @param value revealed value whose decimals {@linkplain UntypedDecimals#fit(XiniValue) fit}
     * @param cancellation cooperative token
     * @return the value with {@code double} numbers for its decimals, or {@code value} itself without decimals
     * @throws IllegalStateException if the decimals do not fit
     */
    @NotNull
    private static XiniValue undeclaredValue(@NotNull final XiniValue value,
                                             @NotNull final Cancellation cancellation) {
        if (!UntypedDecimals.isDecimal(value.type())) {
            return value;
        }
        final XiniType read = UntypedDecimals.asDouble(value.type());
        if (!(SecretPayloads.convert(value, read) instanceof final XiniConversion.Converted converted)) {
            throw new IllegalStateException("a decimal that fits a double was not converted");
        }
        return convertedValue(converted.value(), read, true, cancellation);
    }

    /**
     * Rebuilds one non-composite successful conversion carrier.
     *
     * @param carrier successful scalar carrier
     * @param type requested non-optional type
     * @param adaptable whether a floating-point number stands for the text of its literal
     * @return source-free scalar model value
     * @throws IllegalStateException if the carrier does not match the type category
     */
    @NotNull
    private static XiniValue convertedScalar(@NotNull final Object carrier, @NotNull final XiniType type,
                                             final boolean adaptable) {
        try {
            return switch (type.kind()) {
                case BOOLEAN -> XiniValue.of((Boolean) carrier);
                case INTEGER -> new XiniValue.Int(carrier instanceof final BigInteger integer
                        ? integer : BigInteger.valueOf(((Number) carrier).longValue()), type, false, null);
                case FLOAT -> new XiniValue.Real(((Number) carrier).doubleValue(), type, adaptable, null);
                case DECIMAL -> XiniValue.of((BigDecimal) carrier);
                case TEXT -> new XiniValue.Text((String) carrier, type, null);
                case DURATION -> XiniValue.of((Duration) carrier);
                case PERIOD -> XiniValue.of((Period) carrier);
                case SIZE -> new XiniValue.Size(carrier instanceof final BigInteger integer
                        ? integer : BigInteger.valueOf(((Number) carrier).longValue()), null);
                case QUANTITY -> XiniValue.of((XiniQuantity) carrier);
                case TEMPORAL -> new XiniValue.Temporal((TemporalAccessor) carrier, type, null);
                case STRUCT -> (XiniValue.Struct) carrier;
                case TYPED -> carrier instanceof final XiniValue.Struct variant
                        ? variant : new XiniValue.Typed(type, (String) carrier, null);
                case LIST, MAP, SCRIPT, SECRET ->
                        throw new IllegalStateException("a converted scalar has category " + type.kind());
            };
        } catch (final ClassCastException incompatible) {
            throw new IllegalStateException("a converted scalar has an incompatible carrier", incompatible);
        }
    }

    /**
     * Reports whether a value writes exactly the loaded INI token.
     *
     * <p>The comparison uses the same INI respelling route as an update, because INI values are strings after loading.
     * An identical token is a no-op even when the caller supplied a numeric XINI value.
     *
     * @param value requested revealed value
     * @param oldText loaded value token, or {@code null}
     * @param document defining INI document
     * @param cancellation cooperative token
     * @return whether the generated token equals the loaded token
     */
    private boolean sameIniText(@NotNull final XiniValue value, @Nullable final String oldText,
                                @NotNull final XiniDocument document, @NotNull final Cancellation cancellation) {
        if (oldText == null) {
            // A key without a value reads as the empty text; setting the empty text changes nothing.
            return ValueAgreement.iniTextValue(document.level(), value) instanceof final XiniValue.Text text
                    && text.text().isEmpty();
        }
        final Spelling spelling = LiteralRespeller.respell(oldText,
                ValueAgreement.iniTextValue(document.level(), value),
                XiniLanguage.of(document.level(), document.options()), null, TypeResolver.NONE, cancellation);
        return spelling.isRepresentable() && spelling.text().equals(oldText);
    }

    /**
     * Wraps one requested value when a pending change is secret.
     *
     * @param value requested value
     * @param secret whether the pending path is secret
     * @return masked value when required
     */
    @NotNull
    private static XiniValue secretValue(@NotNull final XiniValue value, final boolean secret) {
        if (!secret || value instanceof XiniValue.Secret) {
            return value;
        }
        return XiniValue.secret(value);
    }

    /**
     * Finds a quantity annotation meaningful from one target file.
     *
     * @param target target resource
     * @param type requested quantity type
     * @param cancellation cooperative token
     * @return local or module-qualified annotation, or {@code null}
     */
    @Nullable
    private String quantityAnnotation(@NotNull final ResourceId target, @NotNull final XiniType type,
                                      @NotNull final Cancellation cancellation) {
        final QuantityDeclaration local = this.evaluator.get(XiniModelQueries.QUANTITY_TYPES,
                new FileKey(this.load, target)).find(type.name());
        if (local != null && type.equals(local.type())) {
            return type.name();
        }
        final ModuleTable modules = this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load);
        for (final ResourceId visible : this.graph.visibleFrom(target)) {
            cancellation.checkCancelled();
            final QuantityTypes quantities = this.evaluator.get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(this.load, visible));
            final QuantityDeclaration declaration = quantities.find(type.name());
            final ModuleName module = modules.nameOf(visible);
            if (declaration != null && declaration.isPublic() && type.equals(declaration.type()) && module != null) {
                return module.text() + "::" + type.name();
            }
        }
        return null;
    }

    /**
     * Finds the names of built-in types that mean another type in one target file.
     *
     * @param target target resource
     * @return test for a name that the file declares or imports
     */
    @NotNull
    private Predicate<String> hiddenTypes(@NotNull final ResourceId target) {
        final AnnotationNames names = this.evaluator.get(XiniModelQueries.ANNOTATION_NAMES,
                new FileKey(this.load, target));
        return name -> {
            final AnnotationNames.Meaning meaning = names.find(name);
            return meaning != null
                    && !(AnnotationNames.PRELUDE.equals(meaning.module()) && name.equals(meaning.name()));
        };
    }

    /**
     * Builds one stable entry anchor from a declaration span.
     *
     * @param document owning document
     * @param declaration active declaration
     * @param cancellation cooperative token
     * @return entry anchor
     * @throws IllegalStateException if model and syntax no longer correspond
     */
    @NotNull
    private AnchorId anchorOf(@NotNull final XiniDocument document, @NotNull final Declaration declaration,
                              @NotNull final Cancellation cancellation) {
        final SyntaxNode node = itemAt(document, declaration.span(), XiniKind.ENTRY, cancellation);
        if (node == null) {
            throw new IllegalStateException("a model declaration does not map to an entry node");
        }
        final AnchorId result = this.anchorMap(document, cancellation).idOf(node);
        if (result == null) {
            throw new IllegalStateException("an entry node has no XINI anchor");
        }
        return result;
    }

    /**
     * Finds the section or entry node at a declaration's span.
     *
     * <p>An item that fills its whole file has the range of the syntax root, and the covering node of that range is the
     * root itself. The item is then found below it.
     *
     * @param document owning document
     * @param span span of the declaration
     * @param kind wanted item kind
     * @param cancellation cooperative token
     * @return item node, or {@code null} when no item of the kind covers the span
     */
    @Nullable
    private static SyntaxNode itemAt(@NotNull final XiniDocument document, @NotNull final Span span,
                                     @NotNull final XiniKind kind, @NotNull final Cancellation cancellation) {
        final SyntaxNode root = document.syntax().root();
        final SyntaxNode covering = root.coveringNode(span.range());
        for (SyntaxNode node = covering; node != null; node = node.parent()) {
            cancellation.checkCancelled();
            if (XiniKind.of(node.kind()) == kind) {
                return node;
            }
        }
        SyntaxNode node = covering;
        while (node != null && XiniKind.of(node.kind()) != kind) {
            cancellation.checkCancelled();
            SyntaxNode inner = null;
            for (final SyntaxNode child : node.children()) {
                if (child.range().contains(span.range())) {
                    inner = child;
                    break;
                }
            }
            node = inner;
        }
        return node;
    }

    /**
     * Returns or completely builds one file's anchor map.
     *
     * @param document owning document
     * @param cancellation cooperative token
     * @return cached complete anchor map
     */
    @NotNull
    private AnchorMap anchorMap(@NotNull final XiniDocument document,
                                @NotNull final Cancellation cancellation) {
        final int rank = this.graph.rank(document.image().resource());
        final AnchorMap cached = this.anchorMaps[rank];
        if (cached != null) {
            return cached;
        }
        final AnchorMap built = XiniAnchors.map(document.syntax(), cancellation);
        this.anchorMaps[rank] = built;
        return built;
    }

    /**
     * Returns or completely builds the mapping from one file's written names to the names it is read by.
     *
     * @param document owning document
     * @param cancellation cooperative token
     * @return cached name mapping
     */
    @NotNull
    private DocumentNames names(@NotNull final XiniDocument document, @NotNull final Cancellation cancellation) {
        final int rank = this.graph.rank(document.image().resource());
        final DocumentNames cached = this.documentNames[rank];
        if (cached != null) {
            return cached;
        }
        final DocumentNames built = DocumentNames.of(Objects.requireNonNull(document.view(), "file view"),
                XiniLanguage.of(document.level(), document.options()), document.iniSectionSeparator(), cancellation);
        this.documentNames[rank] = built;
        return built;
    }

    /**
     * Returns or completely builds one file's fallback insertion style.
     *
     * @param document owning document
     * @param cancellation cooperative token
     * @return cached fallback style
     */
    @NotNull
    private LineStyle styleFallback(@NotNull final XiniDocument document,
                                    @NotNull final Cancellation cancellation) {
        final int rank = this.graph.rank(document.image().resource());
        final LineStyle cached = this.styleFallbacks[rank];
        if (cached != null) {
            return cached;
        }
        final LineStyle built = StyleInference.fallbackForInsertion(document.syntax(),
                document.image().lineEnding(), cancellation);
        this.styleFallbacks[rank] = built;
        return built;
    }

    /**
     * Returns the cached or newly measured source verdict for one graph resource.
     *
     * @param resource graph resource
     * @return source verdict
     * @throws IllegalArgumentException if {@code resource} is outside the load graph
     */
    @NotNull
    private XiniWritability sourceVerdict(@NotNull final ResourceId resource) {
        final int rank = this.graph.rank(resource);
        if (rank < 0) {
            throw new IllegalArgumentException("resource is outside the load graph");
        }
        final XiniWritability cached = this.sourceVerdicts[rank];
        if (cached != null) {
            return cached;
        }
        final XiniFileImage image = this.image(resource);
        final XiniWritability measured;
        if (image.origin() == OriginKind.CLASSPATH || image.origin() == OriginKind.HOST) {
            measured = XiniWritability.SOURCE_IS_RESOURCE;
        } else if (!image.isReproducible()) {
            measured = XiniWritability.SOURCE_NOT_REPRODUCIBLE;
        } else if (image.origin() == OriginKind.MEMORY) {
            measured = this.readOnly.contains(resource)
                    ? XiniWritability.SOURCE_NOT_WRITABLE : XiniWritability.WRITABLE;
        } else {
            final Path requested = resource.toPath();
            XiniWritability fileVerdict = XiniWritability.SOURCE_NOT_WRITABLE;
            if (requested != null) {
                try {
                    final Path real = this.fileStore.realPath(requested);
                    final Path name = real.getFileName();
                    if (name != null && this.fileStore.isWritable(real)
                            && this.fileStore.isWritable(real.resolveSibling(name + ".xini-probe"))) {
                        fileVerdict = XiniWritability.WRITABLE;
                    }
                } catch (final IOException ignoredFailure) {
                    fileVerdict = XiniWritability.SOURCE_NOT_WRITABLE;
                }
            }
            measured = fileVerdict;
        }
        this.sourceVerdicts[rank] = measured;
        return measured;
    }

    /**
     * Constructs one immutable value-free policy request.
     *
     * @param kind operation kind
     * @param path changed path
     * @param definingFile winner's file or {@code null}
     * @param definingFiles all active defining files
     * @param defaultTarget default target or {@code null}
     * @param modifiers effective modifiers
     * @param cancellation cooperative token
     * @return complete request
     */
    @NotNull
    private PlannedRequest request(@NotNull final XiniWriteRequest.Kind kind, @NotNull final XiniPath path,
                                   @Nullable final XiniFileImage definingFile,
                                   @NotNull final List<XiniFileImage> definingFiles,
                                   @Nullable final XiniFileImage defaultTarget,
                                   @NotNull final Set<XiniModifier> modifiers,
                                   @NotNull final Cancellation cancellation) {
        final List<XiniWritability> verdicts = new ArrayList<>(this.files.size());
        for (final XiniFileImage file : this.files) {
            cancellation.checkCancelled();
            verdicts.add(this.sourceVerdict(file.resource()));
        }
        return new PlannedRequest(kind, path, definingFile, definingFiles, defaultTarget,
                this.files, verdicts, modifiers);
    }

    /**
     * Returns one graph document or reports an internal mismatch.
     *
     * @param resource graph resource
     * @return loaded document
     */
    @NotNull
    private XiniDocument document(@NotNull final ResourceId resource) {
        return Objects.requireNonNull(this.graph.find(resource), "graph document");
    }

    /**
     * Returns one graph image.
     *
     * @param resource graph resource
     * @return loaded file image
     */
    @NotNull
    private XiniFileImage image(@NotNull final ResourceId resource) {
        return Objects.requireNonNull(this.document(resource).image(), "loaded image");
    }

    /**
     * Reads active file entries through the configured evaluator.
     *
     * @param resource graph resource
     * @return immutable file entries
     */
    @NotNull
    private FileEntries fileEntries(@NotNull final ResourceId resource) {
        return this.evaluator.get(XiniModelQueries.FILE_ENTRIES, new FileKey(this.load, resource));
    }

    /**
     * Reads active conditional facts through the configured evaluator.
     *
     * @param resource graph resource
     * @return immutable active-item facts
     */
    @NotNull
    private ActiveItems activeItems(@NotNull final ResourceId resource) {
        return this.evaluator.get(XiniModelQueries.ACTIVE_ITEMS, new FileKey(this.load, resource));
    }

    /**
     * Creates a read-only refusal with key and modifier sites.
     *
     * @param path changed path
     * @param keySpan key or section site, possibly {@code null}
     * @param modifiers effective modifiers
     * @return refused result
     */
    @NotNull
    private PlanResult readOnlyRefusal(@NotNull final XiniPath path, @Nullable final Span keySpan,
                                       @NotNull final ModifierSet modifiers) {
        final Span site = modifiers.site(XiniModifier.READ_ONLY);
        final Span primary = keySpan == null ? site : keySpan;
        final Span secondary = primary != null && site != null && !primary.equals(site) ? site : null;
        return refused(path, XiniWritability.READ_ONLY,
                diagnostic(XiniWriteCodes.READ_ONLY, pathArgs(path), primary, "read-only key",
                        secondary == null ? null : new Secondary(secondary, "made read-only here")));
    }

    /**
     * Creates a type-mismatch refusal without value text.
     *
     * <p>For a quantity key the help shows how to build a value of the right type. It is also the explanation when both
     * types have one name and different units, where the message alone names the same type twice. For a decimal that a
     * key without a declared type cannot hold, the help shows the type to declare.
     *
     * @param path changed path
     * @param expected expected key type
     * @param found supplied revealed value
     * @param declared whether the key declares {@code expected}, rather than its current value having that type
     * @param valueSpan current value span, or {@code null}
     * @param keySpan key span
     * @return refused result
     */
    @NotNull
    private PlanResult typeRefusal(@NotNull final XiniPath path, @NotNull final XiniType expected,
                                   @NotNull final XiniValue found, final boolean declared,
                                   @Nullable final Span valueSpan, @NotNull final Span keySpan) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("expected", bounded(expected.name(), MAX_FILE_DISPLAY)),
                Arg.code("found", bounded(found.type().name(), MAX_FILE_DISPLAY))
        };
        final Diagnostic.Builder problem = Diagnostic.builder(XiniWriteCodes.TYPE_MISMATCH,
                        XiniWriteCodes.TYPE_MISMATCH.message(arguments))
                .primary(valueSpan == null ? keySpan : valueSpan, "value of this key");
        final XiniType wanted = expected.nonOptional();
        final Diagnostic.Builder explained;
        if (wanted.kind() == XiniValueKind.QUANTITY) {
            explained = problem.help("pass a `XiniQuantity` of `" + bounded(wanted.name(), MAX_FILE_DISPLAY)
                    + "`, for example `getQuantity(path).withCount(n)`");
        } else if (!declared && UntypedDecimals.isDecimal(found.type()) && hasCompatibleKind(found, expected)) {
            explained = problem.help(declarationAdvice(path, TypeSpelling.spell(found.type(), XiniType::name)));
        } else if (wanted.equals(found.type().nonOptional())) {
            explained = problem.help("outside a script a file can only state a variant without values, as the whole"
                    + " value of a key");
        } else {
            explained = problem;
        }
        return refused(path, XiniWritability.WRITABLE, explained.build());
    }

    /**
     * Creates a source-writability refusal.
     *
     * <p>The message names the key the caller changes and gives the reason as prose; the file that cannot be written
     * is named by a note, because a key can be refused for a file other than the one that defines it: a policy may
     * redirect the change, and a new key goes to the file the planner selected.
     *
     * @param path changed path
     * @param resource refusing graph resource
     * @param verdict source verdict
     * @param span source site, or {@code null}
     * @return refused result
     */
    @NotNull
    private PlanResult notWritable(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                   @NotNull final XiniWritability verdict, @Nullable final Span span) {
        final String reason = switch (verdict) {
            case SOURCE_IS_RESOURCE -> "the file is a class-path or host resource";
            case SOURCE_NOT_WRITABLE -> "the file or its directory is not writable";
            case SOURCE_NOT_REPRODUCIBLE -> "the bytes of the file cannot be reproduced in its charset";
            default -> "the file is not writable";
        };
        final Arg[] arguments = {
                Arg.code("target", Bounded.path(path.toString())),
                Arg.text("reason", reason)
        };
        final Diagnostic.Builder builder = Diagnostic.builder(XiniWriteCodes.NOT_WRITABLE,
                XiniWriteCodes.NOT_WRITABLE.message(arguments));
        final Diagnostic.Builder located = span == null ? builder : builder.primary(span, "defined here");
        return refused(path, verdict, located.note(writtenTo(resource)).build());
    }

    /**
     * Creates a policy refusal.
     *
     * @param path changed path
     * @param reason bounded host or planner reason
     * @return refused result
     */
    @NotNull
    private PlanResult policyRefusal(@NotNull final XiniPath path, @NotNull final String reason) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.text("reason", bounded(reason, MAX_HOST_TEXT))
        };
        return refused(path, XiniWritability.REFUSED_BY_POLICY,
                diagnostic(XiniWriteCodes.REFUSED_BY_POLICY, arguments, null, null, null));
    }

    /**
     * Creates an outside-graph refusal.
     *
     * @param path changed path
     * @param resource selected outside resource
     * @return refused result
     */
    @NotNull
    private PlanResult outsideGraph(@NotNull final XiniPath path, @NotNull final ResourceId resource) {
        final Arg[] arguments = {Arg.code("file", fileDisplay(resource))};
        return refused(path, XiniWritability.REFUSED_BY_POLICY,
                diagnostic(XiniWriteCodes.OUTSIDE_GRAPH, arguments, null, null, null));
    }

    /**
     * Creates a text-representation refusal appropriate to the document level.
     *
     * @param path changed path
     * @param document selected document
     * @param resource selected resource
     * @param value value without a spelling
     * @param cancellation cooperative token
     * @return refused result
     */
    @NotNull
    private PlanResult spellingRefusal(@NotNull final XiniPath path, @NotNull final XiniDocument document,
                                       @NotNull final ResourceId resource, @NotNull final XiniValue value,
                                       @NotNull final Cancellation cancellation) {
        if (document.level() == XiniLevel.INI) {
            return this.iniTextRefusal(path, resource, "the value has no INI representation");
        }
        final XiniType type = ValueAgreement.reveal(value).type();
        final XiniType quantity = quantityLeaf(type);
        if (quantity != null) {
            return this.untypedQuantityRefusal(path, resource, type, quantity, cancellation);
        }
        if (UntypedDecimals.innermost(type).kind() == XiniValueKind.INTEGER) {
            return undeclaredNumberRefusal(path, type, null);
        }
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("expected", "a representable XINI literal"),
                Arg.code("found", "an unsupported value kind")
        };
        return refused(path, XiniWritability.WRITABLE,
                diagnostic(XiniWriteCodes.TYPE_MISMATCH, arguments, null, null, null));
    }

    /**
     * Creates a refusal of quantities for an existing key without a declared type.
     *
     * <p>A unit literal is a quantity only under a type, and a change of a value never adds an annotation to its line.
     * The help shows the annotation to write when the file can name the type.
     *
     * @param path changed path
     * @param resource file that defines the key
     * @param type type of the requested value
     * @param quantity quantity type inside {@code type}
     * @param cancellation cooperative token
     * @return refused result
     */
    @NotNull
    private PlanResult untypedQuantityRefusal(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                              @NotNull final XiniType type, @NotNull final XiniType quantity,
                                              @NotNull final Cancellation cancellation) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("expected", "no declared type"),
                Arg.code("found", bounded(type.nonOptional().equals(quantity) ? quantity.name()
                        : TypeSpelling.spell(type, XiniType::name), MAX_FILE_DISPLAY))
        };
        final String name = this.quantityAnnotation(resource, quantity, cancellation);
        return refused(path, XiniWritability.WRITABLE,
                Diagnostic.builder(XiniWriteCodes.TYPE_MISMATCH, XiniWriteCodes.TYPE_MISMATCH.message(arguments))
                        .help(declarationAdvice(path, name == null ? null
                                : TypeSpelling.spell(type, ignored -> name, this.hiddenTypes(resource))))
                        .build());
    }

    /**
     * Creates a refusal of a number that a key without a declared type would read back as another number or type.
     *
     * @param path changed path
     * @param type type of the requested value
     * @param keySpan key span, or {@code null} for a new key
     * @return refused result
     */
    @NotNull
    private static PlanResult undeclaredNumberRefusal(@NotNull final XiniPath path, @NotNull final XiniType type,
                                                      @Nullable final Span keySpan) {
        final String name = TypeSpelling.spell(type, XiniType::name);
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("expected", "no declared type"),
                Arg.code("found", bounded(name, MAX_FILE_DISPLAY))
        };
        final Diagnostic.Builder problem = Diagnostic.builder(XiniWriteCodes.TYPE_MISMATCH,
                XiniWriteCodes.TYPE_MISMATCH.message(arguments));
        return refused(path, XiniWritability.WRITABLE,
                (keySpan == null ? problem : problem.primary(keySpan, "this key"))
                        .help(declarationAdvice(path, name)).build());
    }

    /**
     * Advises to declare the type of a key, and shows how when the type can be named.
     *
     * @param path changed path
     * @param type spelled type, or {@code null} when the file cannot name it
     * @return help text
     */
    @NotNull
    private static String declarationAdvice(@NotNull final XiniPath path, @Nullable final String type) {
        final String advice = "declare the type of the key in the file first";
        return type == null ? advice : advice + ": `"
                + bounded(ItemNames.key(path.last(), XiniLevel.XINI), MAX_FILE_DISPLAY) + ": "
                + bounded(type, MAX_HOST_TEXT) + " = ...`";
    }

    /**
     * Creates an INI-level representation refusal.
     *
     * @param path changed path
     * @param resource selected resource
     * @param reason bounded non-value reason
     * @return refused result
     */
    @NotNull
    private PlanResult iniTextRefusal(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                      @NotNull final String reason) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("file", fileDisplay(resource)),
                Arg.text("reason", bounded(reason, MAX_HOST_TEXT))
        };
        return refused(path, XiniWritability.WRITABLE,
                diagnostic(XiniWriteCodes.NOT_INI_TEXT, arguments, null, null, null));
    }

    /**
     * Creates a charset refusal without disclosing a character.
     *
     * @param path changed path
     * @param image target image
     * @param valueSpan current value span, or {@code null}
     * @param keySpan key span, or {@code null}
     * @return refused result
     */
    @NotNull
    private PlanResult unencodable(@NotNull final XiniPath path, @NotNull final XiniFileImage image,
                                   @Nullable final Span valueSpan, @Nullable final Span keySpan) {
        final Arg[] arguments = {
                Arg.code("path", Bounded.path(path.toString())),
                Arg.code("charset", bounded(image.charset().name(), MAX_FILE_DISPLAY))
        };
        return refused(path, XiniWritability.WRITABLE,
                diagnostic(XiniWriteCodes.UNENCODABLE, arguments,
                        valueSpan == null ? keySpan : valueSpan, "value of this key", null));
    }

    /**
     * Adds deprecation and conditional notes in stable order.
     *
     * @param notes mutable destination
     * @param path changed path
     * @param modifiers effective modifiers
     * @param site key site, or {@code null}
     * @param conditional whether the target is conditional
     */
    private void addCommonNotes(@NotNull final List<Diagnostic> notes, @NotNull final XiniPath path,
                                @NotNull final ModifierSet modifiers, @Nullable final Span site,
                                final boolean conditional) {
        if (modifiers.contains(XiniModifier.DEPRECATED)) {
            final String message = modifiers.deprecation() == null
                    ? "no replacement was specified" : bounded(modifiers.deprecation(), MAX_HOST_TEXT);
            final Arg[] arguments = {
                    Arg.code("path", Bounded.path(path.toString())),
                    Arg.code("message", message)
            };
            final Span deprecation = modifiers.site(XiniModifier.DEPRECATED);
            notes.add(diagnostic(XiniWriteCodes.DEPRECATED_WRITTEN, arguments,
                    site == null ? deprecation : site, "deprecated key", null));
        }
        if (conditional) {
            notes.add(conditionalNote(path, site));
        }
    }

    /**
     * Creates a conditional-target information note.
     *
     * @param path changed path
     * @param span target site, or {@code null}
     * @return information diagnostic
     */
    @NotNull
    private static Diagnostic conditionalNote(@NotNull final XiniPath path, @Nullable final Span span) {
        return diagnostic(XiniSaveCodes.EDIT_IN_CONDITIONAL_BRANCH,
                new Arg[]{Arg.code("path", Bounded.path(path.toString()))}, span,
                "active conditional definition", null);
    }

    /**
     * Creates an inactive-definition information note.
     *
     * @param path changed path
     * @param span first inactive definition site
     * @return information diagnostic
     */
    @NotNull
    private static Diagnostic inactiveNote(@NotNull final XiniPath path, @NotNull final Span span) {
        return diagnostic(XiniSaveCodes.STILL_DEFINED_IN_INACTIVE_BRANCH,
                new Arg[]{Arg.code("path", Bounded.path(path.toString()))}, span,
                "inactive definition remains here", null);
    }

    /**
     * Builds a diagnostic with optional source sites.
     *
     * @param code write diagnostic declaration
     * @param arguments bounded non-value arguments
     * @param primary primary span, or {@code null}
     * @param primaryLabel primary label, or {@code null}
     * @param secondary secondary site, or {@code null}
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final XiniWriteCodes code, @NotNull final Arg[] arguments,
                                         @Nullable final Span primary, @Nullable final String primaryLabel,
                                         @Nullable final Secondary secondary) {
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message(arguments));
        final Diagnostic.Builder withPrimary = primary == null ? builder : builder.primary(primary, primaryLabel);
        final Diagnostic.Builder withSecondary = secondary == null ? withPrimary
                : withPrimary.secondary(secondary.span(), secondary.label());
        return withSecondary.build();
    }

    /**
     * Builds a reused save diagnostic with optional source sites.
     *
     * @param code save diagnostic declaration
     * @param arguments bounded non-value arguments
     * @param primary primary span, or {@code null}
     * @param primaryLabel primary label, or {@code null}
     * @param secondary secondary site, or {@code null}
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final XiniSaveCodes code, @NotNull final Arg[] arguments,
                                         @Nullable final Span primary, @Nullable final String primaryLabel,
                                         @Nullable final Secondary secondary) {
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message(arguments));
        final Diagnostic.Builder withPrimary = primary == null ? builder : builder.primary(primary, primaryLabel);
        final Diagnostic.Builder withSecondary = secondary == null ? withPrimary
                : withPrimary.secondary(secondary.span(), secondary.label());
        return withSecondary.build();
    }

    /**
     * Creates path-only diagnostic arguments.
     *
     * @param path changed path
     * @return one path argument
     */
    private static Arg @NotNull [] pathArgs(@NotNull final XiniPath path) {
        return new Arg[]{Arg.code("path", Bounded.path(path.toString()))};
    }

    /**
     * Creates the path argument in code style and one named argument in prose.
     *
     * @param path changed path
     * @param name second argument name
     * @param value bounded non-value prose
     * @return two arguments
     */
    private static Arg @NotNull [] pathArgs(@NotNull final XiniPath path,
                                            @NotNull final String name, @NotNull final String value) {
        return new Arg[]{Arg.code("path", Bounded.path(path.toString())), Arg.text(name, value)};
    }

    /**
     * Creates a refusal result containing exactly one error.
     *
     * @param path changed path
     * @param writability refusing verdict
     * @param diagnostic error diagnostic
     * @return refused result
     */
    @NotNull
    private static PlanResult refused(@NotNull final XiniPath path, @NotNull final XiniWritability writability,
                                      @NotNull final Diagnostic diagnostic) {
        return PlanResult.withoutChange(PlanResult.Outcome.REFUSED, path, writability, List.of(diagnostic));
    }

    /**
     * Validates a public key path.
     *
     * @param path candidate key path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     */
    private static void requirePath(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a key path must not be root");
        }
    }

    /**
     * Bounds diagnostic text without splitting a surrogate pair.
     *
     * @param text source text
     * @param maximum maximum UTF-16 length including ellipsis
     * @return bounded text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    private static String bounded(@NotNull final String text, final int maximum) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= maximum) {
            return text;
        }
        int end = maximum - 3;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Returns a bounded display of a resource that never names the directories above it: a file is named by its last
     * path segment, any other resource by its canonical form.
     *
     * @param resource resource identity
     * @return display of at most 256 UTF-16 units
     */
    @NotNull
    static String fileDisplay(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        if (!"file".equals(resource.scheme())) {
            return bounded(canonical, MAX_FILE_DISPLAY);
        }
        return bounded(canonical.substring(Math.max(canonical.lastIndexOf('/'), canonical.lastIndexOf('\\')) + 1),
                MAX_FILE_DISPLAY);
    }

    /**
     * Names the file a refused change would have been written to, for the note of a refusal.
     *
     * @param resource file that would receive the change
     * @return note text with the bounded file name in code style
     */
    @NotNull
    static String writtenTo(@NotNull final ResourceId resource) {
        return "the change would be written to `" + fileDisplay(resource) + "`";
    }

    /**
     * Builds an edit planner with policy and host source classifications.
     *
     * <p>A builder is mutable, not thread-safe, and confined to one thread. Building reads the graph and snapshot once;
     * the resulting planner does not observe later builder changes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Configured query evaluator.
         */
        @NotNull
        private final QueryEvaluator evaluator;
        /**
         * Configured load key.
         */
        @NotNull
        private final LoadKey load;
        /**
         * Selected write policy.
         */
        @NotNull
        private XiniWritePolicy policy;
        /**
         * Selected file-operation provider.
         */
        @NotNull
        private XiniFileStore fileStore;
        /**
         * Host-marked read-only memory resources.
         */
        @NotNull
        private Set<ResourceId> readOnly;
        /**
         * Caller-named function and check paths.
         */
        @NotNull
        private Set<XiniPath> scriptItems;

        /**
         * Creates a builder with documented defaults.
         *
         * @param evaluator configured query evaluator
         * @param load load key
         * @throws NullPointerException if an argument is {@code null}
         */
        private Builder(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load) {
            this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
            this.load = Objects.requireNonNull(load, "load");
            this.policy = XiniWritePolicy.definingFile();
            this.fileStore = XiniFileStore.disk();
            this.readOnly = Set.of();
            this.scriptItems = Set.of();
        }

        /**
         * Selects the write policy called for every prospective persistent change.
         *
         * @param policy write policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        public Builder policy(@NotNull final XiniWritePolicy policy) {
            this.policy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Selects the file-operation provider used for immediate writability checks.
         *
         * @param fileStore file store
         * @return this builder
         * @throws NullPointerException if {@code fileStore} is {@code null}
         */
        @NotNull
        public Builder fileStore(@NotNull final XiniFileStore fileStore) {
            this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
            return this;
        }

        /**
         * Replaces memory resources that the host classifies as read-only.
         *
         * @param resources canonical resource identities
         * @return this builder
         * @throws NullPointerException if the collection or an element is {@code null}
         */
        @NotNull
        public Builder readOnly(@NotNull final Collection<ResourceId> resources) {
            Objects.requireNonNull(resources, "resources");
            final Set<ResourceId> copied = new HashSet<>();
            for (final ResourceId resource : resources) {
                copied.add(Objects.requireNonNull(resource, "resources element"));
            }
            this.readOnly = Set.copyOf(copied);
            return this;
        }

        /**
         * Replaces absolute paths that identify functions, mutable functions, or checks.
         *
         * @param paths caller-discovered script-item paths
         * @return this builder
         * @throws NullPointerException if the collection or an element is {@code null}
         * @throws IllegalArgumentException if an element is root
         */
        @NotNull
        public Builder scriptItems(@NotNull final Collection<XiniPath> paths) {
            Objects.requireNonNull(paths, "paths");
            final Set<XiniPath> copied = new HashSet<>();
            for (final XiniPath path : paths) {
                requirePath(Objects.requireNonNull(path, "paths element"));
                copied.add(path);
            }
            this.scriptItems = Set.copyOf(copied);
            return this;
        }

        /**
         * Reads a successful graph and snapshot and creates the planner.
         *
         * @return a new caller-confined planner
         * @throws IllegalStateException if the root failed to load or the snapshot is not loaded
         */
        @NotNull
        public EditPlanner build() {
            final XiniSourceGraph graph = this.evaluator.get(XiniModelQueries.SOURCE_GRAPH, this.load);
            final XiniResolvedSnapshot snapshot = this.evaluator.get(XiniModelQueries.SNAPSHOT, this.load);
            if (graph.rootFailure() != null || graph.root() == null || !snapshot.isLoaded()) {
                throw new IllegalStateException("a failed load has no editable source state");
            }
            return new EditPlanner(this, graph, snapshot);
        }
    }

    /**
     * Holds one optional secondary diagnostic site.
     *
     * @param span secondary span
     * @param label source label
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Secondary(@NotNull Span span, @NotNull String label) {
    }

    /**
     * Holds one removal note with its deterministic ordering keys.
     *
     * @param rank graph precedence rank
     * @param offset source offset
     * @param diagnostic note diagnostic
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RankedNote(int rank, int offset, @NotNull Diagnostic diagnostic) {
    }

    /**
     * Holds what planning needs to know about a key that a loaded file defines.
     *
     * @param winner definition whose value counts, or would count if it could be read
     * @param occurrences every public definition of the key
     * @param modifiers effective modifiers
     * @param declaredType declared type, or {@code null}
     * @param value loaded value, or {@code null} when it could not be read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record KeyFacts(@NotNull Declaration winner, @NotNull List<Declaration> occurrences,
                            @NotNull ModifierSet modifiers, @Nullable XiniType declaredType,
                            @Nullable XiniValue value) {

        /**
         * Reports whether every view of the value must be masked.
         *
         * @return whether the key is secret
         */
        private boolean isSecret() {
            return this.modifiers.contains(XiniModifier.SECRET);
        }

        /**
         * Returns the shape of the facts without the value.
         *
         * @return bounded description
         */
        @Override
        @NotNull
        public String toString() {
            return "KeyFacts[" + this.occurrences.size() + " occurrences]";
        }
    }

    /**
     * Holds effective section modifiers and the retained read-only site.
     *
     * @param modifiers effective union
     * @param readOnlySite read-only site or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SectionFacts(@NotNull ModifierSet modifiers, @Nullable Span readOnlySite) {
    }

    /**
     * Holds a default insertion target and whether it came from an explicit request.
     *
     * @param target selected image, or {@code null}
     * @param explicit whether a caller selected the target
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TargetChoice(@Nullable XiniFileImage target, boolean explicit) {
    }

    /**
     * Holds either one selected resource or a refusal.
     *
     * @param resource selected resource, or {@code null}
     * @param failure refusal, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DecisionTarget(@Nullable ResourceId resource, @Nullable PlanResult failure) {
    }
}
