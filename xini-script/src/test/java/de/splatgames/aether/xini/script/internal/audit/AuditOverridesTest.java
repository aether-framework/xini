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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the override edges that the audit lists between the files of a load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditOverridesTest {

    /**
     * Loads UTF-8 files with host symbols and every mode granted.
     *
     * @param symbols the host symbols
     * @param namesAndTexts names and texts in turn, the root first
     * @return the overrides of the audit
     */
    @NotNull
    private static List<AuditedOverride> overrides(@NotNull final XiniSymbols symbols,
                                                   @NotNull final String... namesAndTexts) {
        return AuditLoads.bytes(AuditLoads.utf8(namesAndTexts), StandardCharsets.UTF_8, symbols,
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults()).audit().overrides();
    }

    /**
     * Loads UTF-8 files without host symbols.
     *
     * @param namesAndTexts names and texts in turn, the root first
     * @return the overrides of the audit
     */
    @NotNull
    private static List<AuditedOverride> overrides(@NotNull final String... namesAndTexts) {
        return overrides(XiniSymbols.builder().build(), namesAndTexts);
    }

    /**
     * Creates an expected edge.
     *
     * @param path the path
     * @param overridden name of the overridden file
     * @param overriddenLine line of the overridden definition
     * @param overriding name of the overriding file
     * @param offset offset of the overriding definition
     * @param line line of the overriding definition
     * @param mode effective mode of the overriding file
     * @param script whether the new value is a script or a function
     * @param refused whether the model refuses it
     * @return the edge
     */
    @NotNull
    private static AuditedOverride edge(@NotNull final String path, @NotNull final String overridden,
                                        final int overriddenLine, @NotNull final String overriding, final int offset,
                                        final int line, @NotNull final ScriptMode mode, final boolean script,
                                        final boolean refused) {
        return new AuditedOverride(XiniPath.parse(path), AuditLoads.id(overridden), overriddenLine,
                AuditLoads.id(overriding), offset, line, 1, mode, script, refused);
    }

    @Test
    @DisplayName("three files that define one key give two edges in rank order")
    void threeFilesGiveTwoEdges() {
        assertThat(overrides(
                "root.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\nport = 3\n",
                "a.xini", "#xini 1\nport = 1\n",
                "b.xini", "#xini 1\nport = 2\n")).containsExactly(
                edge("port", "a.xini", 2, "b.xini", 8, 2, ScriptMode.DENY, false, false),
                edge("port", "b.xini", 2, "root.xini", 44, 4, ScriptMode.DENY, false, false));
    }

    @Test
    @DisplayName("an overriding function and an overriding computed value are scripts, in path order")
    void overridingFunctionIsScript() {
        assertThat(overrides(
                "root.xini", "#xini 1\n#scripts allow\n#include 'a.xini'\n[s]\nfn f() -> int = 2\n"
                        + "override v = ${ 1 }\n",
                "a.xini", "#xini 1\n[s]\nfn f() -> int = 1\nopen v = 1\n")).containsExactly(
                edge("s.f", "a.xini", 3, "root.xini", 45, 5, ScriptMode.ALLOW, true, false),
                new AuditedOverride(XiniPath.parse("s.v"), AuditLoads.id("a.xini"), 4, AuditLoads.id("root.xini"),
                        72, 6, 10, ScriptMode.ALLOW, true, false));
    }

    @Test
    @DisplayName("a refused override is an edge from the definition that keeps winning")
    void refusedOverrideKeepsPreviousDefinition() {
        assertThat(overrides(
                "root.xini", "#xini 1\n#include 'base.xini'\n#include 'mid.xini'\nport = 3\n",
                "base.xini", "#xini 1\nfinal port = 8080\n",
                "mid.xini", "#xini 1\nport = 2\n")).containsExactly(
                edge("port", "base.xini", 2, "mid.xini", 8, 2, ScriptMode.DENY, false, true),
                edge("port", "base.xini", 2, "root.xini", 49, 4, ScriptMode.DENY, false, true));
    }

    @Test
    @DisplayName("a duplicate in one file gives no edge of its own, a local definition overrides nothing")
    void duplicateInOneFileGivesNoEdge() {
        assertThat(overrides("root.xini", "#xini 1\nk = 1\nk = 2\n")).isEmpty();
        assertThat(overrides(
                "root.xini", "#xini 1\n#include 'a.xini'\nport = 2\nport = 3\nlocal name = 2\n",
                "a.xini", "#xini 1\nport = 1\nname = 1\n")).containsExactly(
                edge("port", "a.xini", 2, "root.xini", 26, 3, ScriptMode.DENY, false, false));
    }

    @Test
    @DisplayName("a symbol reference as the new value is not a script")
    void symbolReferenceIsNoScript() {
        assertThat(overrides(XiniSymbols.builder().define("PORT", "80").build(),
                "root.xini", "#xini 1\n#include 'a.xini'\nport = ${PORT}\n",
                "a.xini", "#xini 1\nport = 1\n")).containsExactly(
                edge("port", "a.xini", 2, "root.xini", 26, 3, ScriptMode.DENY, false, false));
    }

    @Test
    @DisplayName("the overrides of a large load come in slices, so one execution stays below the bound")
    void slices() {
        final int count = 2 * AuditFacts.SLICE + 3;
        final StringBuilder base = new StringBuilder("#xini 1\n");
        final StringBuilder root = new StringBuilder("#xini 1\n#include 'base.xini'\n");
        for (int index = 0; index < count; index++) {
            base.append("k").append(index).append(" = 1\n");
            root.append("k").append(index).append(" = 2\n");
        }
        final List<String> ran = new ArrayList<>();
        final AuditLoads loads = AuditLoads.files("root.xini", root.toString(), "base.xini", base.toString())
                .granted(HostGrants.NONE, new QueryListener() {
                    /**
                     * Records the query of one frame.
                     *
                     * @param frame executed frame
                     * @param nanos execution time
                     */
                    @Override
                    public void executed(@NotNull final QueryFrame frame, final long nanos) {
                        ran.add(frame.query().name());
                    }
                });

        assertThat(loads.audit().overrides()).hasSize(count);
        assertThat(ran).filteredOn("xini.script.auditOverrides"::equals).hasSize(3);
    }
}
