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

package de.splatgames.aether.xini.examples.store;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.EditPlanner;
import de.splatgames.aether.xini.store.PlanResult;
import de.splatgames.aether.xini.store.SavePlan;
import de.splatgames.aether.xini.store.SaveResult;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniStore;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;

/**
 * Provides compiled examples for save options and the two-phase save pipeline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SaveExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private SaveExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds an immutable non-default save policy.
     *
     * @return selected conflict mode and retry count
     */
    @NotNull
    public static String saveOptions() {
        // @formatter:off
        // @start region="saveOptions"
        final XiniSaveOptions options = XiniSaveOptions.defaults()
                .withConflict(XiniSaveOptions.Conflict.OVERWRITE)
                .withCommentRemoval(XiniSaveOptions.CommentRemoval.SAME_LINE)
                .withRetries(8);
        return options.conflict() + " " + options.retries();
        // @end
        // @formatter:on
    }

    /**
     * Loads a memory resource, plans one update and writes it through the disk store.
     *
     * @return successful file status
     * @throws IOException if temporary example setup or cleanup fails
     */
    @NotNull
    public static SaveResult.Status savePipeline() throws IOException {
        final byte[] sourceBytes = "#xini 1\nport = 8080\n".getBytes(StandardCharsets.UTF_8);
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("app.xini", sourceBytes), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        final PlanResult change = EditPlanner.builder(evaluator, load).build().planSet(
                XiniPath.of("port"), XiniValue.of(9090), ChangeLog.empty());
        final ChangeLog changes = change.applyTo(ChangeLog.empty());
        final Path directory = Files.createTempDirectory("xini-save-example-").toRealPath();
        final Path source = Files.write(directory.resolve("app.xini"), sourceBytes);
        final XiniFileStore files = XiniFileStore.disk();
        final Function<ResourceId, Path> paths = ignored -> source;
        try {
            // @formatter:off
            // @start region="savePipeline"
            final SavePlan plan = XiniStore.builder().fileStore(files).paths(paths).build()
                    .plan(evaluator, load, changes);
            final SaveResult result = XiniStore.builder().fileStore(files).paths(paths).build()
                    .save(plan, XiniSaveOptions.defaults());
            return result.files().getFirst().status();
            // @end
            // @formatter:on
        } finally {
            Files.deleteIfExists(source);
            Files.deleteIfExists(directory);
        }
    }
}
