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

package de.splatgames.aether.xini.script.name;

import com.code_intelligence.jazzer.api.CannedFuzzedDataProvider;
import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes item collection through script parsing and preprocessing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptItemsFuzzTest {
    /**
     * Host value that must not cross the diagnostic or result boundary.
     */
    @NotNull private static final String MARKER = "xini-private-host-value-7e314ec6";

    /**
     * Builds bounded item blocks from a fixed vocabulary and checks totality, determinism, codes, and demotion.
     *
     * @param data fuzzed item selectors and branch placement
     */
    @FuzzTest
    void itemBlocksAreTotalAndRespectInactiveDemotion(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 128);
        final StringBuilder activeBody = new StringBuilder();
        final StringBuilder inactiveBody = new StringBuilder();
        boolean activePortDeclaration = false;
        for (int index = 0; index < count; index++) {
            final String item = item(data.consumeInt(0, 8));
            final boolean activeItem = data.consumeBoolean();
            final StringBuilder target = activeItem ? activeBody : inactiveBody;
            target.append(item).append('\n');
            activePortDeclaration |= activeItem && item.equals("const PORT: int = 1;");
        }
        final String source = "#xini 1\n#scripts allow\n#if true\nscript {\n" + activeBody
                + "}\n#else\nscript {\n" + inactiveBody + "}\n#endif\n";
        final XiniSymbols symbols = XiniSymbols.builder().define("PRIVATE_HOST", MARKER)
                .define("PORT", MARKER).build();
        final ScriptLoads.Load first = ScriptLoads.files(Map.of("fuzz.xini", source), "fuzz.xini", symbols);
        final FileKey firstFile = new FileKey(first.key(), first.key().root());
        final ScriptItems firstItems = first.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, firstFile);
        final var firstDiagnostics = first.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, firstFile, Accumulator.DIAGNOSTICS);
        final ActiveItems active = first.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, firstFile);
        final ScriptLoads.Load second = ScriptLoads.files(Map.of("fuzz.xini", source), "fuzz.xini", symbols);
        final FileKey secondFile = new FileKey(second.key(), second.key().root());
        final ScriptItems secondItems = second.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, secondFile);
        final var secondDiagnostics = second.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_ITEMS, secondFile, Accumulator.DIAGNOSTICS);

        assertThat(firstItems.size()).isLessThanOrEqualTo(count);
        if (activePortDeclaration) {
            assertThat(firstDiagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI1726");
        }
        assertThat(secondItems).isEqualTo(firstItems);
        assertThat(secondDiagnostics).isEqualTo(firstDiagnostics);
        assertThat(firstItems.toString()).doesNotContain(MARKER);
        assertThat(firstDiagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.code().id()).startsWith("XINI");
            assertThat(diagnostic.message().toPlainString()).doesNotContain(MARKER);
            assertThat(diagnostic.notes()).allSatisfy(note ->
                    assertThat(note.message().toPlainString()).doesNotContain(MARKER));
            if (!active.isActive(diagnostic.anchorSpan().start())) {
                assertThat(diagnostic.severity().name()).isNotEqualTo("ERROR");
            }
        });
    }

    @Test
    @DisplayName("a canned fuzz path reaches the PORT host-symbol clash")
    void cannedDataReachesSymbolClash() {
        this.itemBlocksAreTotalAndRespectInactiveDemotion(
                CannedFuzzedDataProvider.create(List.of(1, 2, true)));
    }

    /**
     * Returns one fixed-vocabulary item spelling.
     *
     * @param selector bounded vocabulary selector
     * @return item or recovered-item spelling
     */
    @NotNull
    private static String item(final int selector) {
        return switch (selector) {
            case 0 -> "struct A {}";
            case 1 -> "enum B { A }";
            case 2 -> "const PORT: int = 1;";
            case 3 -> "pub type A = int;";
            case 4 -> "use app.base::A;";
            case 5 -> "fn B() -> int = 1;";
            case 6 -> "struct {}";
            case 7 -> "pub";
            default -> "impl A { fn A(self) -> int = 1; }";
        };
    }
}
