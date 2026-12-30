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
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.session.LoadRuntime;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.model.diagnostic.XiniDocCodes;
import de.splatgames.aether.xini.model.doc.DocumentationCheck;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Says whether loads check the documentation of their files and at which lint levels, and runs the check.
 *
 * <p>The check loads the examples of doc comments as files beside the documented file. Such a load grants
 * {@code allow} to its scripts only to check them, as the analysis of an audit does: it runs nothing, and the findings
 * about a missing host grant are left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class DocumentationRun {

    /**
     * The setting of a loader that checks no documentation.
     */
    @NotNull
    public static final DocumentationRun OFF = new DocumentationRun(false, Map.of());

    /**
     * Name of the file that holds an example, beside the documented file.
     */
    private static final String EXAMPLE_NAME = "doc-example.xini";

    /**
     * Label of the load of an example.
     */
    private static final String EXAMPLE_LOAD = "doc-example";

    /**
     * Whether loads check the documentation.
     */
    private final boolean enabled;

    /**
     * Lint levels by lint code.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, LintLevel> levels;

    /**
     * Creates a setting.
     *
     * @param enabled whether loads check the documentation
     * @param levels lint levels by lint code
     */
    private DocumentationRun(final boolean enabled, @NotNull final Map<String, LintLevel> levels) {
        this.enabled = enabled;
        this.levels = levels;
    }

    /**
     * Tells whether loads check the documentation.
     *
     * @return whether the check runs
     */
    public boolean enabled() {
        return this.enabled;
    }

    /**
     * Returns the lint levels.
     *
     * @return levels by lint code
     */
    @NotNull
    @Unmodifiable
    public Map<String, LintLevel> levels() {
        return this.levels;
    }

    /**
     * Returns this setting with the check turned on or off.
     *
     * @param check whether loads check the documentation
     * @return the changed setting
     */
    @NotNull
    public DocumentationRun withCheck(final boolean check) {
        return new DocumentationRun(check, this.levels);
    }

    /**
     * Returns this setting with the level of one lint, which replaces an earlier level of the same lint, whether
     * either of the two is given by name or by code. A level of {@link LintLevel#FORBID} is kept: this setting comes
     * back unchanged.
     *
     * @param lint name or code of a lint of the documentation check
     * @param level its level
     * @return the changed setting
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code lint} names no lint of the documentation check
     */
    @NotNull
    public DocumentationRun withLevel(@NotNull final String lint, @NotNull final LintLevel level) {
        Objects.requireNonNull(lint, "lint");
        Objects.requireNonNull(level, "level");
        final String code = codeOf(lint);
        if (code == null) {
            throw new IllegalArgumentException("no lint of the documentation check is named " + lint);
        }
        if (this.levels.get(code) == LintLevel.FORBID) {
            return this;
        }
        final Map<String, LintLevel> next = new LinkedHashMap<>(this.levels);
        next.put(code, level);
        return new DocumentationRun(this.enabled, Map.copyOf(next));
    }

    /**
     * Returns the code of the lint a name or code names.
     *
     * @param lint name or code
     * @return the code, one of {@code XINI0103}, {@code XINI0120} to {@code XINI0125} and {@code XINI0128}, or
     *     {@code null}, also for {@code XINI0126} and {@code XINI0127}, which are no lints
     */
    @Nullable
    private static String codeOf(@NotNull final String lint) {
        if (matches(XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC.id(), XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC.lint(), lint)) {
            return XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC.id();
        }
        for (final XiniDocCodes code : XiniDocCodes.values()) {
            if (matches(code.id(), code.lint(), lint)) {
                return code.id();
            }
        }
        return null;
    }

    /**
     * Tells whether a lint code is named by a selector.
     *
     * @param id the code
     * @param lint its lint, or {@code null} when it is none
     * @param selector name or code
     * @return whether the code is a lint with that name or code
     */
    private static boolean matches(@NotNull final String id, @Nullable final LintInfo lint,
                                   @NotNull final String selector) {
        return lint != null && (id.equals(selector) || lint.name().equals(selector));
    }

    /**
     * Runs the check on a load and loads the examples of its doc comments.
     *
     * @param evaluator the evaluator of the load
     * @param key key of the load
     * @param cancellation cancellation signal
     * @return the findings of the check
     */
    @NotNull
    public List<Diagnostic> check(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                                  @NotNull final Cancellation cancellation) {
        final XiniLoadOptions options = evaluator.inputOrNull(XiniModelQueries.LOAD_OPTIONS, key);
        final DocumentationCheck.ExampleLoader examples = options == null ? null
                : (file, text, signal) -> example(options, file, text, signal);
        return DocumentationCheck.check(evaluator.get(XiniModelQueries.SOURCE_GRAPH, key),
                evaluator.get(XiniModelQueries.SNAPSHOT, key), this.levels, examples, cancellation);
    }

    /**
     * Loads one example as a file beside the documented file, under the options of the load and with scripts allowed
     * to be checked.
     *
     * <p>The file is named {@code doc-example.xini} and lies in memory, so a file of that name beside the documented
     * one is not read for the example. The messages of its findings are masked as those of a load are.
     *
     * @param options options of the load
     * @param file the documented file
     * @param text the text of the example
     * @param cancellation cancellation signal
     * @return the findings of the load, or {@code null} when no file can stand beside the documented one
     */
    @Nullable
    private static DocumentationCheck.ExampleOutcome example(@NotNull final XiniLoadOptions options,
                                                             @NotNull final XiniDocument file,
                                                             @NotNull final String text,
                                                             @NotNull final Cancellation cancellation) {
        final ResourceId resource = file.image().resource().resolve(EXAMPLE_NAME);
        if (resource == null) {
            return null;
        }
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.MEMORY, new LoadResult.Loaded(
                SourceText.of(resource.canonical(), text), StandardCharsets.UTF_8, false));
        final LoadKey key = new LoadKey(resource, EXAMPLE_LOAD);
        final QueryEvaluator evaluator = LoadRuntime.withDeclaredTypes(() -> QueryEvaluator.builder()
                .maxDepth(LoadSession.QUERY_DEPTH)
                .cancellation(cancellation)
                .input(XiniModelQueries.LOAD_OPTIONS, key,
                        options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)))
                .input(XiniModelQueries.FILE_TEXT, resource, image), key);
        final List<Diagnostic> found = new ArrayList<>();
        for (final Diagnostic diagnostic : evaluator.accumulated(XiniScriptQueries.AUDIT, key,
                Accumulator.DIAGNOSTICS)) {
            if (!AuditSession.grantFinding(diagnostic)) {
                found.add(diagnostic);
            }
        }
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final XiniDocument root = graph.root();
        long read = 0;
        for (final XiniDocument document : graph.documents()) {
            read += document.text().length();
        }
        // the messages of the example are copied into a finding, so they are masked by the example's own secrets
        final List<Diagnostic> shown = RenderPlan.of(graph, evaluator, key, DiagnosticList.of(found), cancellation)
                .show(DiagnosticList.of(found)).stream().map(ShownDiagnostic::shown).toList();
        return new DocumentationCheck.ExampleOutcome(shown, root == null ? null : root.unit().id(),
                Math.max(read, text.length()));
    }

    /**
     * Describes the setting for the description of a loader.
     *
     * @return the description, empty when the check is off
     */
    @NotNull
    @Override
    public String toString() {
        return this.enabled ? ", checkDocumentation" + (this.levels.isEmpty() ? "" : " " + this.levels) : "";
    }
}
