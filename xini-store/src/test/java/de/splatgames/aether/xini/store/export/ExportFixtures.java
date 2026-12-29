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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Loads in-memory XINI files into resolved snapshots for the export tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportFixtures {

    /**
     * A supplier that evaluates nothing and says that no script needs anything from files, as the supplier of a
     * load without scripts does.
     */
    @NotNull
    static final ExportValues SELF_CONTAINED = new ExportValues() {
        @NotNull
        @Override
        public List<ScriptReference> scriptReferences(@NotNull final ResolvedEntry entry) {
            return List.of();
        }
    };

    /**
     * Prevents construction of the helper.
     */
    private ExportFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads one file named {@code app.xini} without any script grant.
     *
     * @param text the file text
     * @return the resolved snapshot
     */
    @NotNull
    static XiniResolvedSnapshot load(@NotNull final String text) {
        return load(Map.of("app.xini", text), "app.xini", ScriptCeiling.silent());
    }

    /**
     * Loads one file named {@code app.xini} with a host ceiling on script mode.
     *
     * @param text the file text
     * @param ceiling the host ceiling
     * @return the resolved snapshot
     */
    @NotNull
    static XiniResolvedSnapshot load(@NotNull final String text, @NotNull final ScriptMode ceiling) {
        return load(Map.of("app.xini", text), "app.xini", ScriptCeiling.of(ceiling));
    }

    /**
     * Loads one file named {@code app.xini} with the path depth limit raised to its ceiling.
     *
     * @param text the file text
     * @return the resolved snapshot
     */
    @NotNull
    static XiniResolvedSnapshot loadDeep(@NotNull final String text) {
        return load(Map.of("app.xini", text), "app.xini", options -> options.withSyntaxLimits(
                options.syntaxLimits().withMaxPathDepth(SyntaxLimits.MAX_PATH_DEPTH_CEILING)));
    }

    /**
     * Loads a root file and the files it includes.
     *
     * @param files the memory files by name, in order
     * @param root the name of the root file
     * @param ceiling the host ceiling on script mode
     * @return the resolved snapshot
     */
    @NotNull
    static XiniResolvedSnapshot load(@NotNull final Map<String, String> files, @NotNull final String root,
                                     @NotNull final ScriptCeiling ceiling) {
        return load(files, root, options -> options.withScriptCeiling(ceiling));
    }

    /**
     * Loads a root file and the files it includes with customised load options.
     *
     * @param files the memory files by name, in order
     * @param root the name of the root file
     * @param customizer changes the default load options
     * @return the resolved snapshot
     */
    @NotNull
    static XiniResolvedSnapshot load(@NotNull final Map<String, String> files, @NotNull final String root,
                                     @NotNull final UnaryOperator<XiniLoadOptions> customizer) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(bytes, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, customizer.apply(XiniLoadOptions.of(resources)))
                .build();
        return evaluator.get(XiniModelQueries.SNAPSHOT, load);
    }

    /**
     * Loads one file named {@code app.xini} without any script grant and lists the codes of its model diagnostics.
     *
     * @param text the file text
     * @return the codes, in report order
     * @since 0.2.0
     */
    @NotNull
    static List<String> codes(@NotNull final String text) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("app.xini", text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return evaluator.accumulated(XiniModelQueries.MODEL_CHECK, load, Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Exports a snapshot without a value supplier and without cancellation.
     *
     * @param snapshot the snapshot
     * @param options the options
     * @return the export result
     */
    @NotNull
    static ExportResult export(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniExport options) {
        return XiniExporter.export(snapshot, SELF_CONTAINED, options,
                de.splatgames.aether.nodes.control.Cancellation.NONE);
    }

    /**
     * Exports a text loaded with {@link #load(String)} and returns the text of the export.
     *
     * @param source the file text
     * @param options the options
     * @return the exported text
     */
    @NotNull
    static String text(@NotNull final String source, @NotNull final XiniExport options) {
        return export(load(source), options).text();
    }
}
