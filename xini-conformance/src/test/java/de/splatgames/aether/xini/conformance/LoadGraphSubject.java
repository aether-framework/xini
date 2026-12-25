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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Produces include-graph and diagnostic snapshots for directory-form cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadGraphSubject implements CaseSubject {

    /**
     * Builds a stateless graph subject.
     *
     * @return reusable subject
     */
    @NotNull
    static LoadGraphSubject create() {
        return new LoadGraphSubject();
    }

    /**
     * Prevents subjects with caller-provided mutable state.
     */
    private LoadGraphSubject() {
    }

    /**
     * Reports that graph cases consume deterministic host settings.
     *
     * @return always {@code true}
     */
    @Override
    public boolean acceptsHost() {
        return true;
    }

    /**
     * Computes one include conformance snapshot.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return deterministic snapshot text
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        final Loaded loaded = load(subject);
        return switch (Objects.requireNonNull(kind, "kind")) {
            case "graph" -> graph(loaded);
            case "level" -> level(loaded);
            case "modes" -> modes(loaded);
            case "modules" -> modules(loaded);
            case "diagnostics" -> diagnostics(loaded);
            case "merged" -> merged(loaded);
            case "values" -> CoreSnapshots.valueLines(loaded.snapshot());
            case "rendered" -> rendered(loaded);
            default -> throw new IllegalArgumentException("unknown snapshot kind '" + kind + "'");
        };
    }

    /**
     * Reports whether model checking produced an error.
     *
     * @param subject case and parsed manifest
     * @return error presence
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return load(subject).diagnostics().stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR);
    }

    /**
     * Checks the fixed include-case shape and requested error mark.
     *
     * @param subject case and parsed manifest
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        final List<String> snapshots = subject.manifest().snapshots();
        if (!snapshots.contains("graph") || !snapshots.contains("diagnostics")
                || snapshots.stream().anyMatch(kind -> !List.of(
                        "graph", "level", "modes", "modules", "diagnostics", "merged", "values", "rendered")
                        .contains(kind))) {
            throw new AssertionError(subject.name() + ": graph cases require graph and diagnostics snapshots; "
                    + "only level, modes, modules, merged, values and rendered may be added");
        }
        final boolean actual = this.hasErrors(subject);
        if (actual != subject.manifest().expectErrors()) {
            throw new AssertionError(subject.name() + ": error mark does not match diagnostics");
        }
    }

    /**
     * Loads every content file under its portable relative memory name.
     *
     * @param subject conformance case
     * @return completed query values
     */
    @NotNull
    private static Loaded load(@NotNull final ConformanceCase subject) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(files, decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(subject.manifest().root(), null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = subject.manifest().host().apply(
                XiniLoadOptions.of(resources).withProfile(subject.manifest().profile()));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final List<Diagnostic> diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        final ModuleTable modules = evaluator.get(XiniModelQueries.MODULE_TABLE, key);
        return new Loaded(key, evaluator, graph, modules, snapshot, diagnostics);
    }

    /**
     * Renders graph documents and edges.
     *
     * @param loaded completed load
     * @return graph snapshot
     */
    @NotNull
    private static String graph(@NotNull final Loaded loaded) {
        final StringBuilder result = new StringBuilder();
        for (final var document : loaded.graph().documents()) {
            final var image = Objects.requireNonNull(document.image(), "graph image");
            result.append("file ").append(image.resource()).append(' ')
                    .append(document.level().name().toLowerCase(Locale.ROOT));
            if (image.resource().equals(loaded.graph().rootResource())) {
                result.append(" root");
            }
            result.append('\n');
        }
        final SourceMap sources = loaded.graph().sources();
        for (final IncludeEdgeInfo edge : loaded.graph().edges()) {
            final SourceUnit unit = sources.unit(edge.directive().unit());
            final int start = edge.directive().start();
            result.append("edge ").append(edge.includer()).append(':')
                    .append(unit.text().lines().lineOf(start) + 1).append(':')
                    .append(unit.text().lines().column(start, ColumnUnit.CODE_POINT) + 1).append(' ')
                    .append(edge.isOptional() ? "include? " : "include ").append(edge.request()).append(' ')
                    .append(edge.outcome().name().toLowerCase(Locale.ROOT));
            if (edge.failure() != null) {
                result.append(' ').append(edge.failure().name().toLowerCase(Locale.ROOT).replace('_', '-'));
            }
            if (edge.target() != null) {
                result.append(" -> ").append(edge.target());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Renders each document's language level and the signal that selected it.
     *
     * @param loaded completed load
     * @return level-detection snapshot
     */
    @NotNull
    private static String level(@NotNull final Loaded loaded) {
        final StringBuilder result = new StringBuilder();
        for (final var document : loaded.graph().documents()) {
            final var image = Objects.requireNonNull(document.image(), "level image");
            final LevelDetection detection = document.detection();
            result.append("file ").append(image.resource()).append(' ')
                    .append(detection.level().name().toLowerCase(Locale.ROOT)).append(' ')
                    .append(detection.reason().name().toLowerCase(Locale.ROOT).replace('_', '-')).append(' ')
                    .append(detection.marker().name().toLowerCase(Locale.ROOT).replace('_', '-'));
            if (detection.markerMajor() >= 0) {
                result.append(' ').append(detection.markerMajor()).append('.').append(detection.markerMinor());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Renders each XINI document's requested, granted and effective script modes.
     *
     * @param loaded completed load
     * @return script-mode snapshot
     */
    @NotNull
    private static String modes(@NotNull final Loaded loaded) {
        final StringBuilder result = new StringBuilder();
        for (final var document : loaded.graph().documents()) {
            if (document.level() != XiniLevel.XINI) {
                continue;
            }
            final var image = Objects.requireNonNull(document.image(), "script-mode image");
            final EffectiveScriptMode mode = loaded.evaluator().get(
                    XiniModelQueries.SCRIPT_MODE, new FileKey(loaded.key(), image.resource()));
            result.append("mode ").append(image.resource())
                    .append(" request=").append(mode.request().keyword())
                    .append(" grant=").append(mode.grant().keyword())
                    .append(" effective=").append(mode.effective().keyword());
            if (mode.isRequested()) {
                result.append(" requested");
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Renders resolved entries in snapshot order without exposing secret values.
     *
     * @param loaded completed load
     * @return merged-entry snapshot
     */
    @NotNull
    private static String merged(@NotNull final Loaded loaded) {
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : loaded.snapshot().entries()) {
            result.append(entry.path()).append('\t');
            final XiniValue value = entry.value();
            if (entry.isSecret()) {
                result.append("***");
            } else if (value == null) {
                result.append('-');
            } else if (value instanceof XiniValue.Script) {
                result.append("${}");
            } else {
                result.append(ModelSnapshots.escape(value.text()));
            }
            result.append('\t').append(entry.winner().origin())
                    .append('\t').append(entry.modifiers())
                    .append('\t').append(entry.provenance().size()).append('\n');
        }
        return result.toString();
    }

    /**
     * Renders named and unnamed files, then the files of each module that has several, then derived conflicts.
     *
     * @param loaded completed load
     * @return module-table snapshot
     */
    @NotNull
    private static String modules(@NotNull final Loaded loaded) {
        final StringBuilder result = new StringBuilder();
        for (final ModuleTable.Entry entry : loaded.modules().files()) {
            final ModuleName name = entry.name();
            if (name == null) {
                result.append("unnamed ").append(entry.resource()).append('\n');
                continue;
            }
            final Span span = Objects.requireNonNull(entry.nameSpan(), "named entry span");
            final SourceUnit unit = loaded.graph().sources().unit(span.unit());
            result.append("module ").append(name.text()).append(' ').append(entry.resource()).append(' ')
                    .append(unit.text().lines().lineOf(span.start()) + 1).append(':')
                    .append(unit.text().lines().column(span.start(), ColumnUnit.CODE_POINT) + 1);
            if (loaded.modules().isDuplicated(name)) {
                result.append(" duplicated");
            }
            result.append('\n');
        }
        final Set<ModuleName> listed = new HashSet<>();
        for (final ModuleTable.Entry entry : loaded.modules().named()) {
            final ModuleName name = Objects.requireNonNull(entry.name(), "named entry name");
            final List<ResourceId> files = loaded.modules().filesOf(name);
            if (files.size() > 1 && listed.add(name)) {
                result.append("files ").append(name.text());
                files.forEach(file -> result.append(' ').append(file));
                result.append('\n');
            }
        }
        for (final ModuleTable.Conflict conflict : loaded.modules().conflicts()) {
            final ModuleName first = Objects.requireNonNull(conflict.first().name(), "first conflict name");
            final ModuleName second = Objects.requireNonNull(conflict.second().name(), "second conflict name");
            result.append("conflict ");
            switch (conflict.kind()) {
                case DUPLICATE_NAME -> result.append("duplicate ").append(second.text()).append(' ')
                        .append(conflict.first().resource()).append(' ').append(conflict.second().resource());
                case CASE_ONLY -> result.append("case ").append(first.text()).append(' ')
                        .append(conflict.first().resource()).append(' ').append(second.text()).append(' ')
                        .append(conflict.second().resource());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Renders sorted diagnostic coordinates.
     *
     * @param loaded completed load
     * @return diagnostics snapshot
     */
    @NotNull
    private static String diagnostics(@NotNull final Loaded loaded) {
        final List<DiagnosticRow> rows = new ArrayList<>();
        for (final Diagnostic diagnostic : loaded.diagnostics()) {
            final Span span = diagnostic.anchorSpan();
            if (span == null) {
                rows.add(new DiagnosticRow("", -1, -1, diagnostic.code().id(), diagnostic.severity()));
            } else {
                final SourceUnit unit = loaded.graph().sources().unit(span.unit());
                rows.add(new DiagnosticRow(unit.text().name(), unit.text().lines().lineOf(span.start()) + 1,
                        unit.text().lines().column(span.start(), ColumnUnit.CODE_POINT) + 1,
                        diagnostic.code().id(), diagnostic.severity()));
            }
        }
        rows.sort(Comparator.comparing(DiagnosticRow::name)
                .thenComparingInt(DiagnosticRow::line)
                .thenComparingInt(DiagnosticRow::column)
                .thenComparing(DiagnosticRow::code)
                .thenComparing(row -> row.severity().name()));
        final StringBuilder result = new StringBuilder();
        for (final DiagnosticRow row : rows) {
            result.append(row.severity().name().toLowerCase(Locale.ROOT)).append(' ').append(row.code()).append(' ');
            if (row.line() < 0) {
                result.append('-');
            } else {
                result.append(row.name()).append(':').append(row.line()).append(':').append(row.column());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Renders accumulated diagnostics, as summaries when a source holds a secret.
     *
     * <p>The expected files are written for a host without drive letters.
     *
     * @param loaded completed load
     * @return human diagnostic snapshot
     */
    @NotNull
    private static String rendered(@NotNull final Loaded loaded) {
        final String text = RenderedView.render(loaded.graph(), loaded.diagnostics());
        return java.io.File.separatorChar == '\\' ? withoutDrives(text) : text;
    }

    /**
     * Replaces the notes that name a missing root on a host with drive letters by those of a host without them.
     *
     * <p>A case is loaded from memory, which grants no root. A host with drives then denies a drive path because no
     * root is granted and a rooted path because it names no drive. A host without drives denies a drive path because
     * it has no drives and a rooted path because no root is granted. So each note has exactly one counterpart.
     *
     * @param text rendered diagnostics of a host with drive letters
     * @return the same text as a host without drive letters renders it
     */
    @NotNull
    static String withoutDrives(@NotNull final String text) {
        return text.replace("= note: no file-system root is granted\n",
                        "= note: drive letters exist only on Windows file systems\n")
                .replace("= note: this path names no drive\n", "= note: no file-system root is granted\n");
    }

    /**
     * Sortable facts of one diagnostic.
     *
     * @param name source name, or empty when locationless
     * @param line one-based line, or {@code -1}
     * @param column one-based column, or {@code -1}
     * @param code diagnostic identifier
     * @param severity diagnostic severity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DiagnosticRow(@NotNull String name, int line, int column, @NotNull String code,
                                 @NotNull Severity severity) {
    }

    /**
     * Holds one evaluator and the completed values shared by snapshot projections.
     *
     * @param key root load key
     * @param evaluator evaluator retaining per-file script-mode queries
     * @param graph source graph
     * @param modules module-name table
     * @param snapshot merged snapshot
     * @param diagnostics accumulated diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Loaded(@NotNull LoadKey key,
                          @NotNull QueryEvaluator evaluator,
                          @NotNull XiniSourceGraph graph,
                          @NotNull ModuleTable modules,
                          @NotNull XiniResolvedSnapshot snapshot,
                          @NotNull List<Diagnostic> diagnostics) {
    }
}
