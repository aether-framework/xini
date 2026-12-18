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

package de.splatgames.aether.xini.examples.script;

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Supplies compiled regions used by script-query API documentation.
 *
 * <p>The class holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptQueryExamples {
    /**
     * Prevents instantiation of the example namespace.
     */
    private ScriptQueryExamples() {
    }

    /**
     * Resolves an imported type from an in-memory two-file load.
     *
     * @return the found imported type
     */
    @NotNull
    public static Resolution<XiniSymbol> scriptScopesLookup() {
        final Map<String, byte[]> sources = Map.of(
                "app.xini", ("#xini 1\n#module app.main\n#scripts allow\n#include 'base.xini'\n"
                        + "script { use app.base::Env; }\n").getBytes(StandardCharsets.UTF_8),
                "base.xini", ("#xini 1\n#module app.base\n#scripts allow\n"
                        + "script { pub struct Env {} }\n").getBytes(StandardCharsets.UTF_8));
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(sources, decoder);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found root = (ResourceLookup.Found) snapshot.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(root.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(snapshot)
                .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, options)
                .build();
        final ResourceId file = load.root();

        // @formatter:off
        // @start region="scriptScopesLookup"
        final ScriptScopes scopes = evaluator.get(XiniScriptQueries.SCOPES, load);
        final ScriptScopes.Lookup lookup = scopes.resolve(file, "Env", XiniNamespace.TYPE);
        return lookup.resolution();
        // @end
        // @formatter:on
    }
}
