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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that nothing is planned against a load that lacks an included file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class UnresolvedIncludePlanTest {

    /**
     * Root file whose include names a file that the tests may leave out.
     */
    private static final String ROOT = "#xini 1\n#include 'base.xini'\nport = 1\n";

    @Test
    @DisplayName("set, insert and remove are refused with XINI4013 while an included file is missing")
    void refusesEveryChangeWithoutTheIncludedFile() {
        final EditPlanner planner = planner(Map.of("app.xini", ROOT));
        final ChangeLog none = ChangeLog.empty();

        assertRefused(planner.planSet(XiniPath.of("port"), XiniValue.of(2), none));
        assertRefused(planner.planSet(XiniPath.of("timeout"), XiniValue.of(2), none));
        assertRefused(planner.planRemove(XiniPath.of("port"), CommentPolicy.ATTACHED, none));
        assertAll(
                () -> assertThat(planner.writability(XiniPath.of("port")))
                        .isEqualTo(XiniWritability.SOURCE_NOT_WRITABLE),
                () -> assertThat(planner.writability(XiniPath.of("timeout")))
                        .isEqualTo(XiniWritability.SOURCE_NOT_WRITABLE));
    }

    @Test
    @DisplayName("a file missing below an included file refuses the change too")
    void refusesForANestedMissingInclude() {
        final EditPlanner planner = planner(Map.of("app.xini", ROOT,
                "base.xini", "#xini 1\n#include 'deeper.xini'\n"));

        assertRefused(planner.planSet(XiniPath.of("port"), XiniValue.of(2), ChangeLog.empty()));
    }

    @Test
    @DisplayName("an optional include of a missing file does not stand in the way of a change")
    void plansWithAMissingOptionalInclude() {
        final EditPlanner planner = planner(Map.of("app.xini", "#xini 1\n#include? 'base.xini'\nport = 1\n"));

        assertThat(planner.planSet(XiniPath.of("port"), XiniValue.of(2), ChangeLog.empty()).outcome())
                .isEqualTo(PlanResult.Outcome.PLANNED);
    }

    @Test
    @DisplayName("replacing a computed expression is refused while an included file is missing")
    void refusesAScriptReplacement() {
        final EditPlanner planner = planner(Map.of("app.xini",
                "#xini 1\n#include 'base.xini'\nsum: int = ${ 1 + 2 }\n"));

        assertRefused(planner.planReplaceScript(XiniPath.of("sum"), XiniValue.of(4), ChangeLog.empty()));
    }

    @Test
    @DisplayName("an optional include of a file that cannot be decoded refuses the change")
    void refusesForAnOptionalIncludeThatCannotBeRead() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", "#xini 1\n#include? 'base.xini'\nport = 1\n".getBytes(StandardCharsets.UTF_8));
        files.put("base.xini", new byte[]{'k', ' ', '=', ' ', (byte) 0xFF, (byte) 0xFE, '\n'});

        assertRefused(plannerOf(files).planSet(XiniPath.of("port"), XiniValue.of(2), ChangeLog.empty()));
    }

    @Test
    @DisplayName("an include cycle refuses the change")
    void refusesForAnIncludeCycle() {
        final EditPlanner planner = planner(Map.of("app.xini", ROOT,
                "base.xini", "#xini 1\n#include 'app.xini'\n"));

        assertRefused(planner.planSet(XiniPath.of("port"), XiniValue.of(2), ChangeLog.empty()));
    }

    /**
     * Asserts that a result is the refusal for a missing include.
     *
     * @param result planning result
     */
    private static void assertRefused(@NotNull final PlanResult result) {
        assertThat(result.outcome()).isEqualTo(PlanResult.Outcome.REFUSED);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI4013");
        assertThat(result.change()).isNull();
    }

    /**
     * Loads {@code app.xini} from memory files and builds a planner for it.
     *
     * @param files file names to source text
     * @return the planner
     */
    @NotNull
    private static EditPlanner planner(@NotNull final Map<String, String> files) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        files.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
        return plannerOf(bytes);
    }

    /**
     * Loads {@code app.xini} from memory files of raw bytes and builds a planner for it.
     *
     * @param bytes file names to file content
     * @return the planner
     */
    @NotNull
    private static EditPlanner plannerOf(@NotNull final Map<String, byte[]> bytes) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(bytes, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        return EditPlanner.builder(evaluator, load).build();
    }
}
