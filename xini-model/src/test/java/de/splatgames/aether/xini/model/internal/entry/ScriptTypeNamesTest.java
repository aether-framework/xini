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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.QuantityFixtures;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which names the script blocks of a file give to its types, and when they are read at all.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptTypeNamesTest {

    @Test
    @DisplayName("structs, enums and aliases are declared, public ones exported, functions and constants are neither")
    void declarationsAreRead() {
        final ScriptTypeNames names = names("""
                #xini 1.1
                #module app
                #scripts deny
                script { struct List { n: int } pub enum Map { A } fn Value() -> int = 1; const Section: int = 1; }
                [s]
                script { pub type Result = int; }
                """);

        assertThat(names.declared()).isEqualTo(Set.of("List", "Map", "Result"));
        assertThat(names.exported()).isEqualTo(Set.of("Map", "Result"));
        assertThat(names.imports()).isEmpty();
    }

    @Test
    @DisplayName("a file without a module name exports nothing")
    void noModuleExportsNothing() {
        final ScriptTypeNames names = names("#xini 1.1\n#scripts deny\nscript { pub enum Map { A } }\n");

        assertThat(names.declared()).isEqualTo(Set.of("Map"));
        assertThat(names.exported()).isEmpty();
    }

    @Test
    @DisplayName("imports are read under their local name, the modules of the language are not")
    void importsAreRead() {
        final ScriptTypeNames names = names("""
                #xini 1.1
                #scripts deny
                script { use a.b::List; use c::Queue as Map; use xini.prelude::Map as Dict; use clock::now; }
                """);

        assertThat(names.imports()).isEqualTo(Map.of(
                "List", new ScriptTypeNames.Import("a.b", "List"),
                "Map", new ScriptTypeNames.Import("c", "Queue"),
                "Dict", new ScriptTypeNames.Import("xini.prelude", "Map")));
        assertThat(names.declared()).isEmpty();
    }

    @Test
    @DisplayName("a block with a syntax error names nothing, its neighbour does")
    void aBrokenBlockNamesNothing() {
        final ScriptTypeNames names = names("""
                #xini 1.1
                #scripts deny
                script { struct List { n: int } fn ( }
                script { struct Map { n: int } }
                """);

        assertThat(names.declared()).isEqualTo(Set.of("Map"));
    }

    @Test
    @DisplayName("a block in an inactive branch names nothing")
    void anInactiveBlockNamesNothing() {
        final ScriptTypeNames names = names("""
                #xini 1.1
                #scripts deny
                #if false
                script { struct List { n: int } }
                #else
                script { struct Map { n: int } }
                #endif
                """);

        assertThat(names.declared()).isEqualTo(Set.of("Map"));
    }

    @Test
    @DisplayName("a file of version 1.0 cannot take a name of the library")
    void theFirstVersionReservesTheNames() {
        final ScriptTypeNames names = names(
                "#xini 1.0\n#scripts deny\nscript { struct List { n: int } struct Own { n: int } }\n");

        assertThat(names.declared()).isEqualTo(Set.of("Own"));
    }

    @Test
    @DisplayName("a file without script blocks and one without a name in question never read the types of scripts")
    void dataFilesDoNotPay() {
        assertThat(executed("#xini 1.1\n[t]\na: int = 1\nb: string = \"script\"\n"))
                .doesNotContain("xini.model.scriptTypeNames");
        assertThat(executed("#xini 1.1\n#scripts deny\nscript { struct List { n: int } }\n[t]\na: List<int> = [1]\n"))
                .contains("xini.model.scriptTypeNames");
    }

    @Test
    @DisplayName("a cancelled load ends while the types of scripts are read")
    void cancellationIsObserved() {
        final String text = "#xini 1.1\n#scripts deny\nscript { struct List { n: int } }\n";
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", text);
        final FileKey file = QuantityFixtures.file(load, "input.xini");
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThatThrownBy(() -> ScriptTypeReader.read(
                load.evaluator().get(XiniModelQueries.DOCUMENT, file), 1, null,
                load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file), source.token()))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Reads the names of one file.
     *
     * @param text complete source
     * @return names
     */
    @NotNull
    private static ScriptTypeNames names(@NotNull final String text) {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", text);
        return load.evaluator().get(ModelQueries.SCRIPT_TYPE_NAMES, QuantityFixtures.file(load, "input.xini"));
    }

    /**
     * Checks one file and lists the queries that ran.
     *
     * @param text complete source
     * @return query names in execution order
     */
    @NotNull
    private static List<String> executed(@NotNull final String text) {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", text);
        final List<String> names = new ArrayList<>();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load.key(), load.options())
                .listener(new QueryListener() {
                    @Override
                    public void executed(@NotNull final QueryFrame frame, final long nanos) {
                        names.add(frame.query().name());
                    }
                })
                .build();
        evaluator.get(XiniModelQueries.MODEL_CHECK, load.key());
        return names;
    }
}
