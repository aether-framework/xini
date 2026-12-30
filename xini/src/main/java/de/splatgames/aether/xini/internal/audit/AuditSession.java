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

package de.splatgames.aether.xini.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.internal.read.OverrideLeniency;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadRuntime;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.session.PreparedLoad;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs one audit: the analysis of a configuration that tells what it contains and would do, without running it.
 *
 * <p>An audit starts like a load, through {@link LoadSession#prepare}, so it sees the same resolvers, roots, limits,
 * symbols and script grants, and a root that cannot be opened gives the same {@code XINI1405} diagnostic. It then asks
 * the audit query instead of building the configuration: no script runs, no schema check and no validator runs, and
 * errors in the files never stop it. A file that requests {@code allow} without being granted it is analysed all the
 * same by a second load that grants {@code allow} to every file; analysis runs nothing, so it grants nothing, and the
 * rows keep the mode of the loader's policy. Its diagnostics are those of the model and script checks of the load,
 * lowered by lenient overrides and capped by the error limit as a load's are, and shown through the secret-aware render
 * plan. The findings of the analysis load are shown separately, without those about a missing host grant: the analysis
 * grants every request, which the host never did, so a finding about a missing grant would say nothing about the file.
 *
 * <p>Both loads share one resource snapshot, so every file is read once and the rows of the analysis describe exactly
 * the bytes whose hash the report names. An audit runs nothing of {@code xini-runtime}: none of the classes it calls
 * is a script engine, though a class of that dependency may be loaded, for example the limits that the loader settings
 * carry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AuditSession {

    /**
     * Options name of the analysis load, which grants {@code allow} to every file and is never run.
     */
    @NotNull
    static final String ANALYSIS = "xini.audit.analysis";

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private AuditSession() {
        throw new AssertionError("no instances");
    }

    /**
     * Audits one root under the loader's settings.
     *
     * <p>A root that cannot be opened gives an empty report that is not complete, no snapshot and the shown failure.
     *
     * @param settings immutable loader settings
     * @param root root to audit
     * @return the report, the snapshot and the shown diagnostics of the audit
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    public static AuditOutcome audit(@NotNull final LoadSettings settings, @NotNull final LoadRoot root) {
        return audit(settings, root, DocumentationRun.OFF);
    }

    /**
     * Audits one root under the loader's settings and checks its documentation when asked.
     *
     * <p>The documentation check runs on a load and on an analysis load whose own findings hold no error, and its
     * findings follow theirs.
     *
     * @param settings immutable loader settings
     * @param root root to audit
     * @param documentation whether and how to check the documentation of the files
     * @return the report, the snapshot and the shown diagnostics of the audit
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Blocking
    public static AuditOutcome audit(@NotNull final LoadSettings settings, @NotNull final LoadRoot root,
                                     @NotNull final DocumentationRun documentation) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(root, "root");
        final Cancellation cancellation = Cancellation.NONE;
        final PreparedLoad prepared = LoadSession.prepare(settings, root, cancellation, System::getenv);
        if (!prepared.isReady()) {
            return new AuditOutcome(XiniAuditReport.of(List.of(), List.of(), List.of(), false), null,
                    prepared.failure().shown(), prepared.failure().shown(), false);
        }
        final LoadKey key = prepared.key();
        final LoadKey analysisKey = new LoadKey(key.root(), ANALYSIS);
        final QueryEvaluator evaluator = LoadRuntime.withDeclaredTypes(() -> QueryEvaluator.builder()
                .maxDepth(LoadSession.QUERY_DEPTH)
                .cancellation(cancellation)
                .input(XiniModelQueries.LOAD_OPTIONS, key, prepared.options())
                .input(XiniModelQueries.LOAD_OPTIONS, analysisKey,
                        prepared.options().withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))), key, analysisKey);
        final XiniAuditReport policy = evaluator.get(XiniScriptQueries.AUDIT, key);
        final boolean forced = AuditMerge.needsAnalysis(policy);
        final XiniAuditReport report = forced
                ? AuditMerge.merge(policy, evaluator.get(XiniScriptQueries.AUDIT, analysisKey))
                : policy;
        final List<Diagnostic> accumulated = documented(evaluator.accumulated(XiniScriptQueries.AUDIT, key,
                Accumulator.DIAGNOSTICS), documentation, evaluator, key, cancellation);
        final DiagnosticList diagnostics = ReportPolicy.apply(
                OverrideLeniency.apply(accumulated, settings.lenientOverrides(), cancellation), settings.maxErrors(),
                cancellation);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final RenderPlan plan = RenderPlan.of(graph, evaluator, key, diagnostics, cancellation);
        final List<ShownDiagnostic> shown = plan.show(diagnostics);
        return new AuditOutcome(report, evaluator.get(XiniModelQueries.SNAPSHOT, key), shown,
                forced ? analysisShown(settings, evaluator, analysisKey, documentation, cancellation) : shown,
                forced);
    }

    /**
     * Adds the findings of the documentation check to the findings of a load that hold no error.
     *
     * @param found findings of the load
     * @param documentation whether and how to check the documentation
     * @param evaluator the evaluator of the load
     * @param key key of the load
     * @param cancellation cancellation signal
     * @return the findings, followed by those of the documentation check
     * @since 0.2.0
     */
    @NotNull
    private static List<Diagnostic> documented(@NotNull final List<Diagnostic> found,
                                               @NotNull final DocumentationRun documentation,
                                               @NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                               @NotNull final Cancellation cancellation) {
        if (!documentation.enabled()
                || found.stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR)) {
            return found;
        }
        final List<Diagnostic> result = new ArrayList<>(found);
        result.addAll(documentation.check(evaluator, key, cancellation));
        return result;
    }

    /**
     * Shows the findings of the analysis load, which grants {@code allow} to every file and never runs a script.
     *
     * <p>The analysis grants what the host never did, so the findings about a missing host grant ({@code XINI2610} to
     * {@code XINI2613}) are not findings of the file and are left out. What the analysis reports is what the file
     * would report under a grant, so a type error of a script that nothing runs is among them.
     *
     * @param settings immutable loader settings
     * @param evaluator the evaluator that ran the analysis
     * @param analysisKey key of the analysis load
     * @param documentation whether and how to check the documentation
     * @param cancellation cancellation signal
     * @return the findings of the analysis load, projected for display
     */
    @NotNull
    private static List<ShownDiagnostic> analysisShown(@NotNull final LoadSettings settings,
                                                       @NotNull final QueryEvaluator evaluator,
                                                       @NotNull final LoadKey analysisKey,
                                                       @NotNull final DocumentationRun documentation,
                                                       @NotNull final Cancellation cancellation) {
        final List<Diagnostic> findings = new ArrayList<>();
        for (final Diagnostic diagnostic : evaluator.accumulated(XiniScriptQueries.AUDIT, analysisKey,
                Accumulator.DIAGNOSTICS)) {
            if (!grantFinding(diagnostic)) {
                findings.add(diagnostic);
            }
        }
        final DiagnosticList list = ReportPolicy.apply(
                OverrideLeniency.apply(documented(findings, documentation, evaluator, analysisKey, cancellation),
                        settings.lenientOverrides(), cancellation), settings.maxErrors(),
                cancellation);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, analysisKey);
        return RenderPlan.of(graph, evaluator, analysisKey, list, cancellation).show(list);
    }

    /**
     * Tells whether a diagnostic reports a missing host grant.
     *
     * @param diagnostic analysis diagnostic
     * @return {@code true} for {@code XINI2610} to {@code XINI2613}
     */
    static boolean grantFinding(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = diagnostic.code();
        return code == XiniScriptCodes.WRITE_NOT_GRANTED
                || code == XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED
                || code == XiniScriptCodes.HOST_SIGNATURE_DIFFERS
                || code == XiniScriptCodes.CAPABILITY_NOT_GRANTED;
    }
}
