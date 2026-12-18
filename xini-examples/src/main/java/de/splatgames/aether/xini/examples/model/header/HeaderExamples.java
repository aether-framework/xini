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

package de.splatgames.aether.xini.examples.model.header;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.diagnostic.XiniModuleCodes;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Supplies the compiled regions embedded in the header and script-mode API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HeaderExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private HeaderExamples() {
    }

    /**
     * Demonstrates choosing the stricter mode.
     *
     * @return effective keyword
     */
    @NotNull
    public static String stricterMode() {
        // @formatter:off
        // @start region="stricterMode"
        final String effective = ScriptMode.stricter(ScriptMode.ALLOW, ScriptMode.TEXT).keyword();
        return effective;
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates deriving an effective mode with its reason.
     *
     * @return effective keyword and reason
     */
    @NotNull
    public static String effectiveMode() {
        // @formatter:off
        // @start region="effectiveMode"
        final EffectiveScriptMode scripts = EffectiveScriptMode.of(
                ScriptMode.ALLOW, true, ScriptMode.TEXT);
        return scripts.effective().keyword() + " " + scripts.reason();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates fallback and canonical-directory grants.
     *
     * @return trusted and fallback keywords
     */
    @NotNull
    public static String scriptCeiling() {
        // @formatter:off
        // @start region="scriptCeiling"
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.DENY)
                .withBelow(ResourceId.parse("mem:/trusted/"), ScriptMode.ALLOW);
        return ceiling.grantFor(ResourceId.parse("mem:/trusted/app.xini")).keyword() + " "
                + ceiling.grantFor(ResourceId.parse("mem:/other/app.xini")).keyword();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates obtaining a file's effective mode from the query graph.
     *
     * @return effective keyword
     */
    @NotNull
    public static String fileScriptMode() {
        final byte[] bytes = "#xini 1\n#scripts allow\nx = ${ 1 }\n".getBytes(StandardCharsets.UTF_8);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("app.xini", bytes),
                XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING));
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        // @formatter:off
        // @start region="fileScriptMode"
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final EffectiveScriptMode scripts = evaluator.get(
                XiniModelQueries.SCRIPT_MODE, new FileKey(key, key.root()));
        return scripts.effective().keyword();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates validating and retaining an exact module name.
     *
     * @return violation and valid name
     */
    @NotNull
    public static String moduleName() {
        // @formatter:off
        // @start region="moduleName"
        final ModuleName.Violation violation = ModuleName.check("app-base");
        final String name = ModuleName.of("app.base").text();
        return violation + " " + name;
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates constructing and querying a module table.
     *
     * @return selected resource and unnamed count
     */
    @NotNull
    public static String moduleTable() {
        // @formatter:off
        // @start region="moduleTable"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "app.base"));
        final ModuleName name = ModuleName.of("app.base");
        final ModuleTable table = ModuleTable.of(List.of(
                new ModuleTable.Entry(ResourceId.parse("mem:/app.xini"), name, Span.of(unit.id(), 0, 8)),
                new ModuleTable.Entry(ResourceId.parse("mem:/legacy.ini"), null, null)));
        return table.find(name) + " " + table.unnamed().size();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates a module-name ceiling lowering its resource answer.
     *
     * @return named and resource-only keywords
     */
    @NotNull
    public static String scriptCeilingModule() {
        // @formatter:off
        // @start region="scriptCeilingModule"
        final ModuleName module = ModuleName.of("app.base");
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(module, ScriptMode.TEXT);
        final ResourceId file = ResourceId.parse("mem:/app.xini");
        return ceiling.grantFor(file, module).keyword() + " " + ceiling.grantFor(file).keyword();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates looking up a module diagnostic explanation.
     *
     * @return whether the expected explanation was loaded
     */
    public static boolean explainModuleCode() {
        // @formatter:off
        // @start region="explainModuleCode"
        return XiniCodeSpace.SPACE.explanation(XiniModuleCodes.INVALID_MODULE_NAME)
                .startsWith("# XINI1500");
        // @end
        // @formatter:on
    }
}
