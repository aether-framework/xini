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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the query-driven construction of a checker environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckEnvironmentsTest {
    private static final String SOURCE = "#xini 1\n#scripts allow\nscript { fn t() -> int = 1; }\n";
    private static final QueryDef<LoadKey, String> ROOT = QueryDef.of("test.checkEnvironmentRoot",
            (context, key) -> CheckEnvironments.forFile(context, key, key.root(), Diagnostics.create(),
                    Budget.builder().build()).toString());
    private static final QueryDef<LoadKey, String> OTHER = QueryDef.of("test.checkEnvironmentOther",
            (context, key) -> {
                try {
                    CheckEnvironments.forFile(context, key, ResourceId.parse("mem:/other.xini"),
                            Diagnostics.create(), Budget.builder().build());
                    return "built";
                } catch (final IllegalArgumentException expected) {
                    return "rejected";
                }
            });

    @Test
    @DisplayName("the environment of the root file is built from the load's queries")
    void buildsFromQueries() {
        final ScriptLoads.Load load = ScriptLoads.load("t.xini", SOURCE);

        assertThat(load.evaluator().get(ROOT, load.key())).startsWith("CheckEnvironment[file=").endsWith("]");
    }

    @Test
    @DisplayName("a file that is not an analysed file of the load is an illegal argument")
    void rejectsUnknownFiles() {
        final ScriptLoads.Load load = ScriptLoads.load("t.xini", SOURCE);

        assertThat(load.evaluator().get(OTHER, load.key())).isEqualTo("rejected");
    }

    @Test
    @DisplayName("the plain form rejects null arguments")
    void rejectsNulls() {
        assertThatThrownBy(() -> CheckEnvironments.of(ResourceId.parse("mem:/t.xini"), null, null, null, null,
                Diagnostics.create(), null, Optional::empty))
                .isInstanceOf(NullPointerException.class).hasMessage("budget");
        assertThat(CheckEnvironment.class).isNotNull();
    }
}
