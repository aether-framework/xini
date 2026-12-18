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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.XiniDocument;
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

/**
 * Replays the declared-type language corpus through the complete model graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclaredTypesCorpusTest {

    /**
     * Resource directory containing declared-type corpus groups.
     */
    @NotNull
    private static final Path ROOT = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/declared");

    /**
     * Creates one dynamic test for every declared-type corpus case.
     *
     * @return generated tests in corpus order
     */
    @TestFactory
    @NotNull
    List<DynamicTest> declaredTypesCorpus() {
        final List<String> files = List.of("table.corpus", "declarations.corpus", "names.corpus",
                "numbers.corpus", "composites.corpus", "text-types.corpus");
        final List<DynamicTest> tests = new ArrayList<>();
        for (final String file : files) {
            final TestGroup group = Corpus.of(ROOT.resolve(file))
                    .expected(DeclaredTypesCorpusTest::dump)
                    .errorPredicate(input -> dump(input).lines().anyMatch(line -> line.startsWith("error ")))
                    .toTests();
            final ArrayDeque<TestNode> pending = new ArrayDeque<>();
            pushReverse(pending, group.children());
            while (!pending.isEmpty()) {
                final TestNode node = pending.pop();
                if (node instanceof final TestCase testCase) {
                    tests.add(DynamicTest.dynamicTest(file + ": " + testCase.name(), () -> testCase.body().run()));
                } else {
                    pushReverse(pending, ((TestGroup) node).children());
                }
            }
        }
        return List.copyOf(tests);
    }

    /**
     * Pushes children in reverse to preserve source order with a stack.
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
     * Produces the deterministic declared-type snapshot of one source.
     *
     * @param input exact source input
     * @return line-oriented model and diagnostic dump
     */
    @NotNull
    private static String dump(@NotNull final String input) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", input);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.append(entry.path());
            if (entry.declaredType() != null) {
                result.append(": ").append(entry.declaredType().name());
            }
            final XiniValue value = entry.value();
            if (value != null) {
                final String text = value instanceof XiniValue.Secret ? XiniValue.MASK : value.text();
                result.append(" = ").append(value.type().name());
                if (!text.isEmpty()) {
                    result.append(' ').append(text);
                }
            }
            result.append('\n');
        }
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT,
                new FileKey(load.key(), load.key().root()));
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
        return result.toString();
    }
}
