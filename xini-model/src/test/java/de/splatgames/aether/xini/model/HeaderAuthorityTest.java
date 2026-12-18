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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that conditional symbols cannot grant script authority.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeaderAuthorityTest {

    /**
     * Conditional sources whose script request must stay silent.
     */
    @NotNull
    private static final List<String> SOURCES = List.of(
            "#xini 1\n#define ON\n#if ON\n#scripts allow\n#endif\nx = ${ 1 }\n",
            "#xini 1\n#if true\n#scripts allow\n#endif\nx = ${ 1 }\n",
            "#xini 1\n#ifdef ON\n#scripts allow\n#endif\n#scripts allow\nx = ${ 1 }\n",
            "#xini 1\n#if ON\n#scripts allow\n#endif\nx = ${ 1 }\n");

    @Test
    @DisplayName("a file's script request is identical under every host symbol table")
    void symbolsNeverChangeScriptAuthority() {
        final List<XiniSymbols> symbolTables = List.of(
                XiniSymbols.builder().build(),
                XiniSymbols.builder().define("ON").build(),
                XiniSymbols.builder().define("ON").overridable("ON").build());

        for (final String source : SOURCES) {
            final List<XiniHeader> headers = new ArrayList<>();
            final List<EffectiveScriptMode> modes = new ArrayList<>();
            final List<String> scriptSources = new ArrayList<>();
            for (final XiniSymbols symbols : symbolTables) {
                final ModelLoads.Load load = ModelLoads.load("app.xini", source,
                        options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))
                                .withSymbols(symbols));
                final FileKey file = new FileKey(load.key(), load.key().root());
                headers.add(load.evaluator().get(XiniModelQueries.HEADER, file));
                modes.add(load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file));
                final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
                final Declaration declaration = entries.declarations().getLast();
                final XiniValue.Script script = (XiniValue.Script) declaration.value();
                scriptSources.add(script.script().source());
            }

            assertAll(
                    () -> assertThat(headers).allMatch(headers.getFirst()::equals),
                    () -> assertThat(headers).allMatch(header -> !header.hasScriptRequest()),
                    () -> assertThat(headers).extracting(XiniHeader::scriptRequest)
                            .containsOnly(ScriptMode.DENY),
                    () -> assertThat(modes).allMatch(modes.getFirst()::equals),
                    () -> assertThat(modes).extracting(EffectiveScriptMode::effective)
                            .containsOnly(ScriptMode.DENY),
                    () -> assertThat(scriptSources).containsOnly(""));
        }
    }

    @Test
    @DisplayName("every marker-less XINI source reports the missing marker at line one column one")
    void markerLessSourcesReportAtTheStart() {
        final List<String> sources = List.of(
                "", "x = 1\n", "# comment\n", "[s]\nx = 1\n", "#if true\nx = 1\n#endif\n");
        final List<XiniSymbols> symbolTables = List.of(
                XiniSymbols.builder().build(),
                XiniSymbols.builder().define("ON").build(),
                XiniSymbols.builder().define("ON").overridable("ON").build());

        for (final String source : sources) {
            for (final XiniSymbols symbols : symbolTables) {
                final ModelLoads.Load load = ModelLoads.load("app.xini", source,
                        options -> options.withSymbols(symbols));
                final FileKey file = new FileKey(load.key(), load.key().root());
                load.evaluator().get(XiniModelQueries.HEADER, file);
                final var diagnostics = load.evaluator().accumulated(
                        XiniModelQueries.HEADER, file, Accumulator.DIAGNOSTICS);
                final Span anchor = Objects.requireNonNull(diagnostics.getFirst().anchorSpan(), "anchor");
                final var lines = load.evaluator().get(XiniModelQueries.DOCUMENT, file).unit().text().lines();

                assertAll(
                        () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                                .containsExactly("XINI0005"),
                        () -> assertThat(lines.lineOf(anchor.start()) + 1).isEqualTo(1),
                        () -> assertThat(lines.column(anchor.start(), ColumnUnit.CODE_POINT) + 1).isEqualTo(1));
            }
        }
    }

    @Test
    @DisplayName("reading script mode does not evaluate active items")
    void headerDoesNotDependOnActiveItems() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#if true\nx = 1\n#endif\n");
        final FileKey file = new FileKey(load.key(), load.key().root());

        load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file);
        final long before = load.evaluator().statistics().executions();
        load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final long after = load.evaluator().statistics().executions();

        assertThat(after).isEqualTo(before + 1L);
    }
}
