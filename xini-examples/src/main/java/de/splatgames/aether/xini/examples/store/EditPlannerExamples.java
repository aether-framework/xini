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
import de.splatgames.aether.xini.store.XiniWriteDecision;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

/**
 * Provides compiled examples for edit planning and host write policies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditPlannerExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private EditPlannerExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Plans one persistent value replacement without changing source text.
     *
     * @return the result category and planned literal spelling
     */
    @NotNull
    public static String planSet() {
        // @formatter:off
        // @start region="planSet"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
                #xini 1
                [server]
                port = 8080
                """.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        final PlanResult result = EditPlanner.builder(evaluator, load).build().planSet(
                XiniPath.of("server", "port"), XiniValue.of(9090), ChangeLog.empty());
        return result.outcome() + " "
                + Objects.requireNonNull(result.change(), "planned change").spelling();
        // @end
        // @formatter:on
    }

    /**
     * Creates a host policy that refuses writes to one protected path.
     *
     * @return value-free write policy
     */
    @NotNull
    public static XiniWritePolicy writePolicy() {
        // @formatter:off
        // @start region="writePolicy"
        return request -> request.path().equals(XiniPath.of("server", "port"))
                ? XiniWriteDecision.refuse("the host owns the server port")
                : XiniWriteDecision.proceed();
        // @end
        // @formatter:on
    }
}
