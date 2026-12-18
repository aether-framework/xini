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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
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
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Replays conditional evaluation against pinned empty and populated host symbol sets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalEvaluationCorpusTest {

    /**
     * Resource directory containing the two symbol-set corpora.
     */
    @NotNull
    private static final Path ROOT = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/condition");

    @TestFactory
    @NotNull
    List<DynamicTest> conditionalEvaluationCorpus() {
        final XiniSymbols none = XiniSymbols.of("Linux", "amd64", 25);
        final XiniSymbols production = none.toBuilder()
                .define("PROFILE", "prod")
                .define("MAX_WORKERS", 64L)
                .define("DEBUG")
                .define("MODE", "a")
                .overridable("MODE")
                .build();
        final List<TestGroup> groups = List.of(
                corpus("symbols-none.corpus", options -> options.withSymbols(none)),
                corpus("symbols-prod.corpus", options -> options.withSymbols(production)));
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
     * Configures one corpus under one fixed host table.
     *
     * @param file corpus file name
     * @param configure option transformation
     * @return immutable generated test group
     */
    @NotNull
    private static TestGroup corpus(@NotNull final String file,
                                    @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        return Corpus.of(ROOT.resolve(file))
                .expected(input -> dump(input, configure))
                .errorPredicate(input -> dump(input, configure).lines()
                        .anyMatch(line -> line.startsWith("error ")))
                .toTests();
    }

    /**
     * Pushes children in reverse order so an explicit stack preserves corpus order.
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
     * Produces deterministic symbols, entries, inactive ranges, and diagnostics.
     *
     * @param input complete source text
     * @param configure option transformation
     * @return line-oriented literal facts
     */
    @NotNull
    private static String dump(@NotNull final String input,
                               @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", input, configure);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        final StringBuilder result = new StringBuilder();
        result.append("symbols");
        boolean found = false;
        for (final String name : active.symbols().names()) {
            if (active.symbols().originOf(name) != XiniSymbols.Origin.FILE) {
                continue;
            }
            final SymbolValue value = Objects.requireNonNull(active.symbols().find(name), "file symbol");
            result.append(' ').append(name).append('=').append(((SymbolValue.Constant) value).literal());
            found = true;
        }
        if (!found) {
            result.append(" -");
        }
        result.append('\n');
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.append(entry.path()).append(" = ");
            final XiniValue value = entry.value();
            if (value instanceof XiniValue.Secret) {
                result.append(XiniValue.MASK);
            } else if (value != null) {
                result.append(value.text());
            }
            result.append('\n');
        }
        for (final var range : active.inactiveRanges()) {
            result.append("inactive ").append(range.start()).append("..").append(range.end()).append('\n');
        }
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        for (final Diagnostic diagnostic : diagnostics) {
            final var span = Objects.requireNonNull(diagnostic.anchorSpan(), "diagnostic anchor");
            final int start = span.start();
            result.append(diagnostic.severity().name().toLowerCase(Locale.ROOT)).append(' ')
                    .append(diagnostic.code().id()).append(' ')
                    .append(document.unit().text().lines().lineOf(start) + 1).append(':')
                    .append(document.unit().text().lines().column(start, ColumnUnit.CODE_POINT) + 1).append('\n');
        }
        return result.toString();
    }
}
