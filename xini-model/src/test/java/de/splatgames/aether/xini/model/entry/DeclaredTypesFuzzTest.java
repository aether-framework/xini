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
package de.splatgames.aether.xini.model.entry;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes declared annotations and values through the complete model graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclaredTypesFuzzTest {

    /**
     * Bounded type spellings covering scalar, composite and invalid forms.
     */
    @NotNull
    private static final List<String> TYPES = List.of(
            "bool", "i8", "i16", "int", "long", "u8", "u16", "u32", "u64",
            "float", "double", "char", "string", "bigint", "decimal", "path", "uri", "duration", "period",
            "size", "date", "time", "datetime", "offsetdatetime", "List<int>",
            "Map<string, decimal>", "int?", "int??", "Env", "List");

    /**
     * Loads bounded arbitrary value text and checks successful typing and determinism.
     *
     * @param data fuzzed type selector and value text
     */
    @FuzzTest
    void declaredTypes(@NotNull final FuzzedDataProvider data) {
        final String type = TYPES.get(data.consumeInt(0, TYPES.size() - 1));
        final String value = data.consumeString(256).replace('\n', ' ').replace('\r', ' ');
        final String source = "k: " + type + " = " + value + '\n';
        final ModelLoads.Load first = ModelLoads.load("app.xini", source);
        final XiniResolvedSnapshot snapshot = first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key());
        final var diagnostics = first.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, first.key(), Accumulator.DIAGNOSTICS);
        final boolean hasError = diagnostics.stream()
                .anyMatch(diagnostic -> diagnostic.severity().name().equals("ERROR"));
        final ResolvedEntry entry = snapshot.find(XiniPath.of("k"));
        if (!hasError && entry != null && entry.value() != null && entry.declaredType() != null) {
            final XiniValue typed = entry.value();
            assertThat(typed instanceof XiniValue.Script
                    || typed.type().equals(entry.declaredType().nonOptional())).isTrue();
            if (!(typed instanceof XiniValue.Script)) {
                assertThat(LiteralClassifier.conform(typed, entry.declaredType()).value()).isEqualTo(typed);
                assertThat(XiniConversion.convert(typed, entry.declaredType()))
                        .isInstanceOf(XiniConversion.Converted.class);
            }
        }
        final ModelLoads.Load second = ModelLoads.load("app.xini", source);
        assertThat(second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key())).isEqualTo(snapshot);
        assertThat(second.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, second.key(), Accumulator.DIAGNOSTICS)).isEqualTo(diagnostics);
    }

    /**
     * Module spellings for a qualified annotation: valid, unknown, malformed and case-different.
     */
    @NotNull
    private static final List<String> MODULES = List.of("app.base", "app.nope", "app..x", "App.base", "app");

    /**
     * Type names of the named file: public, private, unknown and a near miss.
     */
    @NotNull
    private static final List<String> NAMES = List.of("Ticks", "Lives", "Nope", "Tick", "Caf\u00e9");

    /**
     * Loads two files with a fuzzed qualified annotation and value and checks determinism and totality.
     *
     * @param data fuzzed module, name and value text
     */
    @FuzzTest
    void qualifiedQuantities(@NotNull final FuzzedDataProvider data) {
        final String module = MODULES.get(data.consumeInt(0, MODULES.size() - 1));
        final String name = NAMES.get(data.consumeInt(0, NAMES.size() - 1));
        final String value = data.consumeString(64).replace('\n', ' ').replace('\r', ' ');
        final String untyped = data.consumeString(16).replace('\n', ' ').replace('\r', ' ');
        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n"
                + "unit Lives { hp = 1 }\npub unit Caf\u00e9 { c = 1 }\nw: Ticks = 1t\n");
        sources.put("input.xini", "#xini 1\n#include 'base.xini'\nunit Ticks { t = 1, sec = 20t }\n"
                + "w: " + module + "::" + name + " = " + value + "\nv = " + untyped + "\ndelay = 40t\n");
        final ModelLoads.Load first = ModelLoads.files(sources, "input.xini", options -> options);
        final XiniResolvedSnapshot snapshot = first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key());
        final var diagnostics = first.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, first.key(), Accumulator.DIAGNOSTICS);
        final ModelLoads.Load second = ModelLoads.files(sources, "input.xini", options -> options);
        assertThat(second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key())).isEqualTo(snapshot);
        assertThat(second.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, second.key(), Accumulator.DIAGNOSTICS)).isEqualTo(diagnostics);
        assertThat(diagnostics).allMatch(diagnostic -> diagnostic.code().id().startsWith("XINI"));
    }
}
