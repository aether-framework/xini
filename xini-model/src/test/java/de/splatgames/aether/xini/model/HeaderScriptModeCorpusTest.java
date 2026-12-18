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
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Replays the committed marker and script-mode model corpus.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeaderScriptModeCorpusTest {

    /**
     * Resource directory containing header and script-mode cases.
     */
    @NotNull
    private static final Path ROOT = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/header");

    @TestFactory
    @NotNull
    List<DynamicTest> headerAndScriptModeCorpus() {
        final List<TestGroup> groups = List.of(
                corpus("marker.corpus", "app.xini", UnaryOperator.identity()),
                corpus("marker-required.corpus", "app.xini", options -> options.withMarkerRequired(true)),
                corpus("marker-ini.corpus", "app.ini", UnaryOperator.identity()),
                corpus("scripts-silent-host.corpus", "app.xini", UnaryOperator.identity()),
                corpus("scripts-host-text.corpus", "app.xini",
                        options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT))),
                corpus("scripts-host-allow.corpus", "app.xini",
                        options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))));
        final List<DynamicTest> tests = new ArrayList<>();
        for (final TestGroup group : groups) {
            final ArrayDeque<TestNode> pending = new ArrayDeque<>();
            pushReverse(pending, group.children());
            while (!pending.isEmpty()) {
                final TestNode node = pending.pop();
                if (node instanceof final TestCase testCase) {
                    tests.add(DynamicTest.dynamicTest(testCase.name(), () -> testCase.body().run()));
                } else {
                    pushReverse(pending, ((TestGroup) node).children());
                }
            }
        }
        return List.copyOf(tests);
    }

    /**
     * Configures one single-file corpus group.
     *
     * @param file corpus file name
     * @param sourceName source name deciding language level
     * @param configure load option transformation
     * @return immutable generated test group
     */
    @NotNull
    private static TestGroup corpus(@NotNull final String file, @NotNull final String sourceName,
                                    @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        return Corpus.of(ROOT.resolve(file))
                .expected(input -> dump(sourceName, input, configure))
                .errorPredicate(input -> dump(sourceName, input, configure).lines()
                        .anyMatch(line -> line.startsWith("error ")))
                .toTests();
    }

    /**
     * Pushes child nodes in reverse so an explicit stack preserves document order.
     *
     * @param pending work stack
     * @param children ordered children
     */
    private static void pushReverse(@NotNull final ArrayDeque<TestNode> pending,
                                    @NotNull final List<TestNode> children) {
        for (int index = children.size() - 1; index >= 0; index--) {
            pending.push(children.get(index));
        }
    }

    /**
     * Produces literal header, effective-mode, entry and diagnostic facts for one source.
     *
     * @param sourceName source name deciding language level
     * @param input exact source input
     * @param configure load option transformation
     * @return line-oriented deterministic dump
     */
    @NotNull
    private static String dump(@NotNull final String sourceName, @NotNull final String input,
                               @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final ModelLoads.Load load = ModelLoads.load(sourceName, input, configure);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniHeader header = load.evaluator().get(XiniModelQueries.HEADER, file);
        final EffectiveScriptMode mode = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final StringBuilder result = new StringBuilder();
        result.append("scripts ")
                .append(header.hasScriptRequest() ? header.scriptRequest().keyword() : "none")
                .append(' ').append(mode.effective().keyword()).append(' ').append(mode.reason()).append('\n');
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.append(entry.path()).append(" = ");
            if (entry.value() instanceof final XiniValue.Script script) {
                result.append("script ").append(script.script().line()).append(':').append(script.script().column())
                        .append(' ').append(script.script().source().length());
            } else if (entry.value() instanceof XiniValue.Secret) {
                result.append(XiniValue.MASK);
            } else if (entry.value() != null) {
                result.append(entry.value().text());
            }
            result.append('\n');
        }
        appendDiagnostics(result, load, file);
        return result.toString();
    }

    /**
     * Appends source-located model diagnostics without diagnostic arguments or source text.
     *
     * @param result output buffer
     * @param load model load
     * @param file root file key
     */
    private static void appendDiagnostics(@NotNull final StringBuilder result,
                                          @NotNull final ModelLoads.Load load,
                                          @NotNull final FileKey file) {
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        for (final var diagnostic : diagnostics) {
            final var span = diagnostic.anchorSpan();
            if (span == null) {
                continue;
            }
            final int start = span.start();
            result.append(diagnostic.severity().name().toLowerCase(Locale.ROOT)).append(' ')
                    .append(diagnostic.code().id()).append(' ')
                    .append(document.unit().text().lines().lineOf(start) + 1).append(':')
                    .append(document.unit().text().lines().column(start, ColumnUnit.CODE_POINT) + 1).append('\n');
        }
    }
}
