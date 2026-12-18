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

package de.splatgames.aether.xini.examples.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.store.diagnostic.XiniExportCodes;
import de.splatgames.aether.xini.store.export.ExportResult;
import de.splatgames.aether.xini.store.export.ExportValues;
import de.splatgames.aether.xini.store.export.XiniExport;
import de.splatgames.aether.xini.store.export.XiniExporter;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Provides compiled examples for exporting a resolved configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private ExportExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads a configuration held in memory.
     *
     * @param text the text of the file {@code app.xini}
     * @return the resolved snapshot
     */
    @NotNull
    public static XiniResolvedSnapshot load(@NotNull final String text) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(
                Map.of("app.xini", text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return evaluator.get(XiniModelQueries.SNAPSHOT, load);
    }

    /**
     * Exports a snapshot as compact JSON.
     *
     * @param snapshot the resolved configuration
     * @return the JSON text
     */
    @NotNull
    public static String exportJson(@NotNull final XiniResolvedSnapshot snapshot) {
        // @formatter:off
        // @start region="exportJson"
        final ExportResult result = XiniExporter.export(
                snapshot, ExportValues.NONE, XiniExport.json().withIndent(0), Cancellation.NONE);
        return result.text();
        // @end
        // @formatter:on
    }

    /**
     * Exports a snapshot as flattened XINI with a comment naming the origin of each key.
     *
     * @param snapshot the resolved configuration
     * @return the flattened XINI text
     */
    @NotNull
    public static String exportFlat(@NotNull final XiniResolvedSnapshot snapshot) {
        // @formatter:off
        // @start region="exportFlat"
        final ExportResult result = XiniExporter.export(
                snapshot, ExportValues.NONE, XiniExport.flatXini().withOrigins(true), Cancellation.NONE);
        return result.text();
        // @end
        // @formatter:on
    }

    /**
     * Exports a snapshot as JSON including the values of secret keys.
     *
     * @param snapshot the resolved configuration
     * @return the JSON text, which holds secret values
     */
    @NotNull
    public static String revealSecrets(@NotNull final XiniResolvedSnapshot snapshot) {
        // @formatter:off
        // @start region="revealSecrets"
        final XiniExport options = XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL);
        return XiniExporter.export(snapshot, ExportValues.NONE, options, Cancellation.NONE).text();
        // @end
        // @formatter:on
    }

    /**
     * Looks up the explanation of an export code.
     *
     * @return whether the explanation of {@code XINI4105} starts with its identifier
     */
    public static boolean explainExportCode() {
        // @formatter:off
        // @start region="explainExportCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniExportCodes.EXPORT_TOO_LARGE);
        return explanation.startsWith("# XINI4105");
        // @end
        // @formatter:on
    }
}
