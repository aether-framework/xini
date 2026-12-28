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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.read.OverrideLeniency;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.script.ExecutorUnavailableException;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.internal.state.HostChanges;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Runs one bounded model load and converts every input failure into diagnostic data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadSession {

    /**
     * Maximum active query depth, selected below default-stack overflow measurements.
     */
    public static final int QUERY_DEPTH = 128;

    /**
     * Prevents construction of the static load session.
     *
     * @throws AssertionError always
     */
    private LoadSession() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads one root without a caller cancellation token.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @return the loaded state or failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    @Blocking
    public static LoadOutcome load(@NotNull final LoadSettings settings, @NotNull final LoadRoot root) {
        return load(settings, root, Cancellation.NONE);
    }

    /**
     * Loads one root and applies an optional validator after successful language checks.
     *
     * <p>The host token of the settings cancels the load. It is observed only while the load runs: the loaded state
     * keeps a token that never reports cancellation, so no later read of the state ends as cancelled.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @param validator post-language validator, or {@code null}
     * @return the loaded state or failure
     * @throws NullPointerException if {@code settings} or {@code root} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the host token is cancelled during the load
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    @Blocking
    public static LoadOutcome load(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                   @Nullable final LoadValidator validator) {
        final Cancellation host = Objects.requireNonNull(settings, "settings").hostCancellation();
        if (host == Cancellation.NONE) {
            return load(settings, root, Cancellation.NONE, System::getenv, validator);
        }
        try (OperationCancellation operation = new OperationCancellation(host)) {
            return load(settings, root, operation, System::getenv, validator);
        }
    }

    /**
     * Loads one root through one resolver snapshot and one batch evaluator.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @param cancellation cooperative cancellation token
     * @return the loaded state or failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    @Blocking
    public static LoadOutcome load(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                   @NotNull final Cancellation cancellation) {
        return load(settings, root, cancellation, System::getenv, null);
    }

    /**
     * Loads one root with an injected environment reader.
     *
     * <p>The function is called only for explicitly allowed names and exactly once per such name. This overload permits
     * deterministic tests without widening the facade's environment authority.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @param cancellation cooperative cancellation token
     * @param environment exact-name environment reader returning null for an unset name
     * @return the loaded state or failure
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    @Blocking
    public static LoadOutcome load(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                   @NotNull final Cancellation cancellation,
                                   @NotNull final Function<String, @Nullable String> environment) {
        return load(settings, root, cancellation, environment, null);
    }

    /**
     * Loads one root with injected environment access and an optional post-language validator.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @param cancellation cooperative cancellation token
     * @param environment exact-name environment reader returning null for an unset name
     * @param validator post-language validator, or {@code null}
     * @return the loaded state or failure
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    @Blocking
    public static LoadOutcome load(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                   @NotNull final Cancellation cancellation,
                                   @NotNull final Function<String, @Nullable String> environment,
                                   @Nullable final LoadValidator validator) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(environment, "environment");
        final PreparedLoad prepared = prepare(settings, root, cancellation, environment);
        if (!prepared.isReady()) {
            return LoadOutcome.failed(prepared.failure());
        }
        final QueryEvaluator evaluator = LoadRuntime.withDeclaredTypes(() -> LoadRuntime.withScripts(
                QueryEvaluator.builder()
                        .maxDepth(QUERY_DEPTH)
                        .cancellation(cancellation)
                        .input(XiniModelQueries.LOAD_OPTIONS, prepared.key(), prepared.options()),
                prepared.key(), settings), prepared.key());
        return complete(settings, evaluator, prepared.key(), 1L, validator, cancellation);
    }

    /**
     * Builds the resolvers of one root, looks the root up and assembles the options of its load.
     *
     * <p>A load and an audit both start here, so they see the same resolvers, roots, limits, symbols, level and script
     * ceiling, and a root that cannot be opened fails in both with the same {@code XINI1405} diagnostic. Nothing of the
     * root is read yet: the resolver snapshot answers the lookup, the first query reads the bytes.
     *
     * @param settings immutable loader settings
     * @param root root descriptor
     * @param cancellation cooperative cancellation token
     * @param environment exact-name environment reader returning null for an unset name
     * @return the key and options of the load, or the failure of an unreadable root
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    public static PreparedLoad prepare(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                       @NotNull final Cancellation cancellation,
                                       @NotNull final Function<String, @Nullable String> environment) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(environment, "environment");

        final long maxFileBytes = settings.loadLimits().maxFileBytes();
        final SourceLoader configured = XiniResolvers.decoder(settings.charset(), maxFileBytes);
        final SourceLoader rootDecoder = root.isUtf8()
                ? XiniResolvers.decoder(StandardCharsets.UTF_8, maxFileBytes) : configured;

        final Path realRoot;
        if (root.isFile()) {
            final Path absolute = root.file().toAbsolutePath().normalize();
            try {
                realRoot = absolute.toRealPath();
            } catch (final IOException exception) {
                return PreparedLoad.failed(unreadable(shownFile(absolute, jailRoots(settings)),
                        unreadableReason(exception)));
            }
            if (realRoot.getParent() == null) {
                return PreparedLoad.failed(unreadable(Bounded.tail(realRoot.toString()), "the path is a directory"));
            }
        } else {
            realRoot = null;
        }

        final List<Path> roots = roots(settings, realRoot, cancellation);
        final ResourceResolver fileSystem = roots.isEmpty()
                ? null : fileSystem(roots, configured, settings, cancellation);
        final List<Function<? super String, byte @Nullable []>> memorySets = settings.memorySets(cancellation);
        final List<ClasspathMember> classpathMembers = settings.classpathMembers();
        final List<ResourceResolver> hostResolvers = settings.hostResolvers();
        final boolean hasIncludeResolver = fileSystem != null || !memorySets.isEmpty() || !classpathMembers.isEmpty()
                || !hostResolvers.isEmpty();
        final ResourceResolver rootMember;
        if (root.isFile()) {
            rootMember = Objects.requireNonNull(fileSystem, "root file system resolver");
        } else if (root.isResource()) {
            rootMember = root.resourceMember().resolver(configured);
        } else if (root.isResolved()) {
            rootMember = root.resolver();
        } else if (root.isRootOnly()) {
            // text has no place of its own: its includes are answered by the members the host configured, in order
            final byte[] text = Objects.requireNonNull(root.bytes().apply(root.name()), "root text");
            rootMember = XiniResolvers.standalone(root.name(), text, rootDecoder);
        } else {
            rootMember = XiniResolvers.memory(root.bytes(), rootDecoder);
        }
        final List<ResourceResolver> members = new ArrayList<>();
        if (!root.isFile()) {
            members.add(rootMember);
            if (root.isRootOnly() && !hasIncludeResolver && !root.isResource()) {
                members.add(new RootOnlyResolver(root.name(), rootMember));
            }
        }
        if (fileSystem != null) {
            members.add(fileSystem);
        }
        for (final Function<? super String, byte @Nullable []> files : memorySets) {
            cancellation.checkCancelled();
            members.add(XiniResolvers.memory(files, configured));
        }
        for (final ClasspathMember member : classpathMembers) {
            cancellation.checkCancelled();
            members.add(member.resolver(configured));
        }
        members.addAll(hostResolvers);
        final ResourceResolver resolver = members.size() == 1 ? members.getFirst() : XiniResolvers.chain(members);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);

        final String request;
        final String display;
        if (root.isFile()) {
            final Path checkedRoot = Objects.requireNonNull(realRoot, "realRoot");
            request = checkedRoot.toUri().toString();
            // a link that leaves the roots is named by its own path: the name of its target is not the caller's
            display = roots.stream().anyMatch(checkedRoot::startsWith) ? shownFile(checkedRoot, roots)
                    : shownFile(root.file().toAbsolutePath().normalize(), roots);
        } else if (root.isResource()) {
            request = root.name();
            final String prefix = root.resourceMember().prefix();
            display = "classpath:/" + (prefix.isEmpty() ? "" : prefix + '/') + request;
        } else if (root.isResolved()) {
            request = root.name();
            display = request;
        } else {
            request = root.name();
            display = "mem:/" + request;
        }

        final ResourceLookup lookup = rootMember.resolve(request, null);
        final ResourceLookup.Found found;
        if (lookup instanceof final ResourceLookup.Found resolved) {
            found = resolved;
        } else if (lookup instanceof ResourceLookup.NotFound) {
            return PreparedLoad.failed(unreadable(Bounded.tail(display), "the file does not exist"));
        } else if (lookup instanceof final ResourceLookup.Denied denied) {
            return PreparedLoad.failed(unreadable(Bounded.tail(display), Bounded.head(denied.reason())));
        } else if (lookup instanceof final ResourceLookup.Invalid invalid) {
            return PreparedLoad.failed(unreadable(Bounded.tail(display), Bounded.head(invalid.reason())));
        } else {
            return PreparedLoad.failed(unreadable(Bounded.tail(display), "the file cannot be opened"));
        }

        final XiniSymbols symbols = symbols(settings, environment, cancellation);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions base = XiniLoadOptions.of(resources)
                .withProfile(settings.profile())
                .withMarkerRequired(settings.markerRequired())
                .withLimits(settings.loadLimits())
                .withSyntaxLimits(settings.syntaxLimits())
                .withSymbols(symbols)
                .withScriptCeiling(settings.ceiling(LoadSession::realPath, cancellation));
        final XiniLevel forced = settings.forcedLevel() == null ? root.forcedLevel() : settings.forcedLevel();
        final XiniLoadOptions leveled = forced == null ? base : base.withForcedLevel(forced);
        final XiniLoadOptions options = settings.iniSectionSeparator() < 0
                ? leveled : leveled.withIniSectionSeparator(settings.iniSectionSeparator());
        return PreparedLoad.ready(key, options);
    }

    /**
     * Checks an evaluated load and turns it into a state or a failure.
     *
     * <p>An executor factory of the host that throws or returns no executor fails the load with one
     * {@code XINI5011} that renders nothing of what the factory said.
     *
     * @param settings immutable loader settings
     * @param evaluator evaluator holding the options and files of the load
     * @param key load identity
     * @param revision revision of the loaded state
     * @param validator post-language validator, or {@code null}
     * @param cancellation cooperative cancellation token
     * @return the loaded state or failure
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is less than one
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the query graph violates its contract
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    public static LoadOutcome complete(@NotNull final LoadSettings settings, @NotNull final QueryEvaluator evaluator,
                                       @NotNull final LoadKey key,
                                       @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                                       @Nullable final LoadValidator validator,
                                       @NotNull final Cancellation cancellation) {
        try {
            return completeHosted(settings, evaluator, key, revision, validator, cancellation);
        } catch (final ExecutorUnavailableException unavailable) {
            final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.INTERNAL_ERROR,
                            XiniAccessCodes.INTERNAL_ERROR.message())
                    .note("the executor factory of the host threw or returned no executor").build();
            return LoadOutcome.failed(Failure.of(DiagnosticList.of(List.of(diagnostic)),
                    RenderPlan.human(SourceMap.create())));
        }
    }

    /**
     * Checks an evaluated load whose executor factory may fail.
     *
     * <p>A load whose settings carry live changes runs no {@code check}: the configuration the changes come from has
     * run its checks against them already.
     *
     * @param settings immutable loader settings
     * @param evaluator evaluator holding the options and files of the load
     * @param key load identity
     * @param revision revision of the loaded state
     * @param validator post-language validator, or {@code null}
     * @param cancellation cooperative cancellation token
     * @return the loaded state or failure
     * @throws ExecutorUnavailableException if the executor factory of the host fails
     */
    @NotNull
    private static LoadOutcome completeHosted(@NotNull final LoadSettings settings,
                                              @NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                              @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                                              @Nullable final LoadValidator validator,
                                              @NotNull final Cancellation cancellation) {
        final LoadChecks checks = new LoadChecks(settings.scriptLimits(), settings.scriptHost());
        final HostChanges changes = settings.hostChanges();
        final DiagnosticList diagnostics = findings(settings, evaluator, key, revision, validator, cancellation,
                changes == null ? checks : null);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final RenderPlan plan = RenderPlan.of(graph, evaluator, key, diagnostics, cancellation);
        if (diagnostics.hasErrors()) {
            return LoadOutcome.failed(Failure.of(diagnostics, plan));
        }
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final LiveLayer live = changes == null ? LiveLayer.empty() : changes.layer(evaluator, key, snapshot);
        final PublishedState loaded = new PublishedState(snapshot, diagnostics, graph.sources(), plan, evaluator,
                settings.quantityRecords(), revision, Objects.requireNonNullElseGet(checks.state(),
                        () -> LoadRuntime.scriptState(evaluator, key, snapshot, live, settings,
                                () -> runsScripts(evaluator, key, snapshot, Cancellation.NONE))))
                .withStrictStrings(settings.strictStrings());
        return LoadOutcome.loaded(live.isEmpty() ? loaded : loaded.continuing(revision, live));
    }

    /**
     * Computes the loaded state of files that were just saved.
     *
     * <p>The files are written already, so errors cannot stop the configuration from continuing with them. They are
     * possible although a save checks all of its files together before it writes the first one: if it could write only
     * some of them, what is stored can be a combination that does not load or that the schema refuses. Such errors are
     * left out of the state; the next load reports them. For the same reason no schema check runs here: it is code of
     * the application and could fail. The state then has no findings of the schema.
     *
     * @param settings immutable loader settings
     * @param evaluator evaluator reading the saved files
     * @param key load identity
     * @param revision revision of the resulting state
     * @param previous scripts of the state that was saved; their settled cells are carried over
     * @return the state, or {@code null} when the saved files give no complete model
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is less than one
     */
    @Nullable
    public static PublishedState afterSave(@NotNull final LoadSettings settings,
                                           @NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                           @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                                           @NotNull final ScriptState previous) {
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        if (!snapshot.isLoaded() || snapshot.isTruncated()) {
            return null;
        }
        final DiagnosticList all = findings(settings, evaluator, key, revision, null, Cancellation.NONE, null);
        final List<Diagnostic> kept = new ArrayList<>();
        Diagnostic firstError = null;
        for (final Diagnostic diagnostic : all) {
            if (diagnostic.severity() != Severity.ERROR) {
                kept.add(diagnostic);
            } else if (firstError == null) {
                firstError = diagnostic;
            }
        }
        final DiagnosticList diagnostics = DiagnosticList.of(kept);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final ScriptState scripts = LoadRuntime.carried(previous, evaluator, key, snapshot, settings, firstError);
        return new PublishedState(snapshot, diagnostics, graph.sources(),
                RenderPlan.of(graph, evaluator, key, diagnostics, Cancellation.NONE), evaluator,
                settings.quantityRecords(), revision, scripts).withStrictStrings(settings.strictStrings());
    }

    /**
     * Returns what adds the grants of the host to an evaluator that reads the files of a load again.
     *
     * <p>An evaluator that checks files before a save or after it carries only the inputs of the model; without the
     * grants every {@code extern} declaration of its files would be unbound and refuse the save.
     *
     * @param settings immutable loader settings
     * @param key load identity
     * @return the inputs to give the builder of the evaluator
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Consumer<QueryEvaluator.Builder> grantInputs(@NotNull final LoadSettings settings,
                                                               @NotNull final LoadKey key) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(key, "key");
        return builder -> builder.input(XiniScriptQueries.HOST_GRANTS, key, settings.scriptHost().grants());
    }

    /**
     * Returns what adds the scripts of a load to an evaluator that reads its files again.
     *
     * <p>An evaluator of saved files carries only the inputs of the model; without the scripts its state could not
     * evaluate a computed key.
     *
     * @param settings immutable loader settings
     * @param key load identity
     * @return the inputs to give the builder of the evaluator
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Consumer<QueryEvaluator.Builder> scriptInputs(@NotNull final LoadSettings settings,
                                                                @NotNull final LoadKey key) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(key, "key");
        return builder -> LoadRuntime.withScripts(builder, key, settings);
    }

    /**
     * Collects the findings of the language checks and, when they have no error, of the validator.
     *
     * @param settings immutable loader settings
     * @param evaluator evaluator holding the options and files of the load
     * @param key load identity
     * @param revision revision of the provisional state
     * @param validator post-language validator, or {@code null}
     * @param cancellation cooperative cancellation token
     * @param checks the checks to run once the constants succeeded, or {@code null} to run none
     * @return bounded findings in report order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the model returns an incomplete snapshot without an error
     */
    @NotNull
    private static DiagnosticList findings(@NotNull final LoadSettings settings,
                                           @NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                           final long revision, @Nullable final LoadValidator validator,
                                           @NotNull final Cancellation cancellation,
                                           @Nullable final LoadChecks checks) {
        final List<Diagnostic> accumulated = new ArrayList<>(evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS));
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final boolean scripted = runsScripts(evaluator, key, snapshot, cancellation);
        if (scripted) {
            // the script check accumulates the diagnostics of the model again; each is reported once
            final Set<Diagnostic> seen = new HashSet<>(accumulated);
            for (final Diagnostic diagnostic : evaluator.accumulated(XiniScriptQueries.SCRIPT_CHECK, key,
                    Accumulator.DIAGNOSTICS)) {
                if (seen.add(diagnostic)) {
                    accumulated.add(diagnostic);
                }
            }
        }
        final List<Diagnostic> lowered = new ArrayList<>(
                OverrideLeniency.apply(accumulated, settings.lenientOverrides(), cancellation));
        if (scripted && !DiagnosticList.of(lowered).hasErrors()) {
            LoadRuntime.constantsAndChecks(lowered, evaluator, key, settings, snapshot, cancellation, checks);
        }
        final DiagnosticList language = DiagnosticList.of(lowered);
        if ((!snapshot.isLoaded() || snapshot.isTruncated()) && !language.hasErrors()) {
            throw new IllegalStateException("the model returned an incomplete snapshot without an error");
        }
        final List<Diagnostic> merged = new ArrayList<>(lowered);
        if (!language.hasErrors() && validator != null) {
            final RenderPlan provisionalPlan = RenderPlan.of(graph, evaluator, key, language, cancellation);
            final PublishedState provisional = new PublishedState(
                    snapshot, language, graph.sources(), provisionalPlan, evaluator, settings.quantityRecords(),
                    revision).withStrictStrings(settings.strictStrings());
            merged.addAll(Objects.requireNonNull(
                    validator.validate(provisional, cancellation), "validator diagnostics"));
        }
        return ReportPolicy.apply(merged, settings.maxErrors(), cancellation);
    }

    /**
     * Reports whether a file of a complete load runs scripts.
     *
     * <p>Only files above the INI level can request scripts, so a load of INI files asks no script question at all.
     *
     * @param evaluator evaluator of the load
     * @param key load identity
     * @param snapshot snapshot of the load
     * @param cancellation cooperative cancellation token
     * @return {@code true} if the snapshot is complete and the effective mode of one of its files is {@code allow}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean runsScripts(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                       @NotNull final XiniResolvedSnapshot snapshot,
                                       @NotNull final Cancellation cancellation) {
        if (!snapshot.isLoaded() || snapshot.isTruncated()) {
            return false;
        }
        for (final XiniFile file : snapshot.files()) {
            cancellation.checkCancelled();
            if (file.level() != XiniLevel.INI && evaluator.get(XiniModelQueries.SCRIPT_MODE,
                    new FileKey(key, snapshot.resource(file))).runsScripts()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Limits an in-memory root source to its initial root request.
     *
     * <p>Text and byte sources carry their root content but grant no authority to resolve includes. Requests below the
     * root therefore become policy denials rather than missing files, so mandatory and optional includes report the
     * same no-resolver diagnostic. The resolver is the last member of a chain behind the memory resolver that owns the
     * root bytes, so the root keeps its memory origin and stays writable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RootOnlyResolver implements ResourceResolver {

        /**
         * Stable denial detail presented for requests outside the supplied root.
         */
        private static final String NO_RESOLVER = "this source has no resolver; pass one to the loader";

        /**
         * Exact request that opens the root source.
         */
        @NotNull
        private final String rootRequest;

        /**
         * Resolver that decodes and loads the root bytes.
         */
        @NotNull
        private final ResourceResolver delegate;

        /**
         * Stores the sole permitted request and its byte source.
         *
         * @param rootRequest exact root request
         * @param delegate resolver owning the root bytes
         * @throws NullPointerException if an argument is {@code null}
         */
        private RootOnlyResolver(@NotNull final String rootRequest, @NotNull final ResourceResolver delegate) {
            this.rootRequest = Objects.requireNonNull(rootRequest, "rootRequest");
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        /**
         * Resolves the root only when it has no including source.
         *
         * @param request requested resource text
         * @param base including resource, or {@code null} for the root
         * @return root lookup result or the no-resolver denial
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            if (base == null && request.equals(this.rootRequest)) {
                return this.delegate.resolve(request, null);
            }
            return new ResourceLookup.Denied(NO_RESOLVER);
        }

        /**
         * Loads the root through its decoder-owning delegate.
         *
         * @param resource canonical resource identity
         * @param cancellation cooperative cancellation token
         * @return delegated load result
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            return this.delegate.load(Objects.requireNonNull(resource, "resource"),
                    Objects.requireNonNull(cancellation, "cancellation"));
        }

        /**
         * Delegates directory listing for the root source.
         *
         * @param directory canonical directory identity
         * @param cancellation cooperative cancellation token
         * @return delegated listing result
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
            return this.delegate.list(Objects.requireNonNull(directory, "directory"),
                    Objects.requireNonNull(cancellation, "cancellation"));
        }

        /**
         * Delegates environment reads unchanged.
         *
         * @param name exact environment variable name
         * @return delegated environment value
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Override
        public EnvironmentValue environment(@NotNull final String name) {
            return this.delegate.environment(Objects.requireNonNull(name, "name"));
        }
    }

    /**
     * Creates the resolver that a load uses for includes of disk files.
     *
     * <p>It sees the disk as it is now. The resolver of a finished load keeps its first answers.
     *
     * @param settings immutable loader settings
     * @param realRoot real path of the root file, or null for another source kind
     * @param cancellation cooperative cancellation token
     * @return new resolver, or null when the load may include no disk file
     * @throws NullPointerException if {@code settings} or {@code cancellation} is {@code null}
     */
    @Nullable
    @Blocking
    public static ResourceResolver includeFiles(@NotNull final LoadSettings settings, @Nullable final Path realRoot,
                                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Path> roots = roots(Objects.requireNonNull(settings, "settings"), realRoot, cancellation);
        return roots.isEmpty() ? null : fileSystem(roots, XiniResolvers.decoder(settings.charset(),
                settings.loadLimits().maxFileBytes()), settings, cancellation);
    }

    /**
     * Resolves the complete file-system root set for the current load.
     *
     * @param settings immutable loader settings
     * @param realRoot real disk root, or null for another source kind
     * @param cancellation cooperative cancellation token
     * @return roots in jail then additional-grant order
     */
    @NotNull
    private static List<Path> roots(@NotNull final LoadSettings settings, @Nullable final Path realRoot,
                                    @NotNull final Cancellation cancellation) {
        final List<Path> result = new ArrayList<>();
        final Path jail = settings.jail();
        if (jail != null) {
            result.add(realPath(jail));
        } else if (realRoot != null) {
            result.add(Objects.requireNonNull(realRoot.getParent(), "real root parent"));
        }
        for (final Path root : settings.allowedRoots()) {
            cancellation.checkCancelled();
            final Path resolved = realPath(root);
            if (!result.contains(resolved)) {
                result.add(resolved);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Lists the jail as the only root, for a failure that happens before the roots are known.
     *
     * @param settings load settings
     * @return the jail, or nothing
     */
    @NotNull
    private static List<Path> jailRoots(@NotNull final LoadSettings settings) {
        final Path jail = settings.jail();
        return jail == null ? List.of() : List.of(jail.toAbsolutePath().normalize());
    }

    /**
     * Names a file for a message: below the first root by its relative path, below a later root with a
     * {@code [root N]/} prefix, and else by its last segment, so a message never names a directory above the root.
     *
     * <p>This is the naming of {@code FileSystemSource.displayName} in {@code xini-model}, which names the files of
     * a load in every other message and location; the two must agree.
     *
     * @param file absolute file path
     * @param roots allowed roots in load order
     * @return the bounded display name
     */
    @NotNull
    private static String shownFile(@NotNull final Path file, @NotNull final List<Path> roots) {
        final Path path = file.toAbsolutePath().normalize();
        for (int index = 0; index < roots.size(); index++) {
            final Path root = roots.get(index).toAbsolutePath().normalize();
            if (path.startsWith(root) && !path.equals(root)) {
                final String relative = root.relativize(path).toString().replace('\\', '/');
                return Bounded.tail(Bounded.oneLine(index == 0 ? relative : "[root " + (index + 1) + "]/" + relative));
            }
        }
        final Path last = path.getFileName();
        return Bounded.tail(Bounded.oneLine(last == null ? path.toString() : last.toString()));
    }

    /**
     * Builds the current file-system resolver from already resolved roots.
     *
     * @param roots non-empty real or normalized roots
     * @param decoder configured decoder
     * @param settings loader settings with the link policy and the directories as the host spelled them
     * @param cancellation cooperative cancellation token
     * @return one immutable file-system resolver
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static ResourceResolver fileSystem(@NotNull final List<Path> roots,
                                               @NotNull final SourceLoader decoder,
                                               @NotNull final LoadSettings settings,
                                               @NotNull final Cancellation cancellation) {
        final ResourcePolicy.Builder policy = ResourcePolicy.builder();
        policy.symlinks(settings.followsLinks() ? SymlinkPolicy.FOLLOW_WITHIN_ROOTS : SymlinkPolicy.NEVER_FOLLOW);
        policy.loader(decoder);
        for (final Path root : roots) {
            cancellation.checkCancelled();
            policy.allowRoot(root);
        }
        return XiniResolvers.fileSystem(policy.build(), spellings(settings));
    }

    /**
     * Collects the directories that the host granted by a spelling other than their real path.
     *
     * @param settings immutable loader settings
     * @return real path by spelling, empty when every directory was named by its real path
     */
    @NotNull
    private static Map<Path, Path> spellings(@NotNull final LoadSettings settings) {
        final List<Path> granted = new ArrayList<>(settings.allowedRoots());
        if (settings.jail() != null) {
            granted.add(settings.jail());
        }
        final Map<Path, Path> result = new HashMap<>();
        for (final Path directory : granted) {
            final Path real = realPath(directory);
            if (!real.equals(directory)) {
                result.put(directory, real);
            }
        }
        return result;
    }

    /**
     * Overlays explicitly allowed environment values onto host symbols.
     *
     * @param settings immutable loader settings
     * @param environment exact-name reader
     * @param cancellation cooperative cancellation token
     * @return symbols for this load
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static XiniSymbols symbols(@NotNull final LoadSettings settings,
                                       @NotNull final Function<String, @Nullable String> environment,
                                       @NotNull final Cancellation cancellation) {
        if (settings.environmentNames().isEmpty()) {
            return settings.hostSymbols();
        }
        final XiniSymbols.Builder result = settings.hostSymbols().toBuilder();
        cancellation.checkCancelled();
        for (final String name : settings.environmentNames()) {
            cancellation.checkCancelled();
            final String value = environment.apply(name);
            if (value != null) {
                try {
                    result.define(name, value);
                } catch (final IllegalArgumentException malformed) {
                    // A malformed environment value is absent. Its content must not enter any output.
                }
            }
        }
        return result.build();
    }

    /**
     * Resolves a configured directory for the current load and retains its normalized spelling on I/O failure.
     *
     * @param path absolute normalized directory spelling
     * @return current real path or normalized spelling
     */
    @NotNull
    private static Path realPath(@NotNull final Path path) {
        try {
            return path.toRealPath();
        } catch (final IOException ignored) {
            return path.normalize();
        }
    }

    /**
     * Maps one real-path failure to a stable non-sensitive reason.
     *
     * @param exception real-path failure
     * @return stable reason without exception text
     */
    @NotNull
    private static String unreadableReason(@NotNull final IOException exception) {
        if (exception instanceof NoSuchFileException) {
            return "the file does not exist";
        }
        if (exception instanceof AccessDeniedException) {
            return "access is denied";
        }
        return "the path cannot be resolved";
    }

    /**
     * Builds one locationless unreadable-root failure.
     *
     * @param path bounded display path
     * @param reason bounded stable reason
     * @return the failure
     */
    @NotNull
    private static Failure unreadable(@NotNull final String path, @NotNull final String reason) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniIncludeCodes.FILE_UNREADABLE,
                XiniIncludeCodes.FILE_UNREADABLE.message(Arg.path("path", path), Arg.text("reason", reason))).build();
        final SourceMap sources = SourceMap.create();
        return Failure.of(DiagnosticList.of(List.of(diagnostic)), RenderPlan.human(sources));
    }
}
