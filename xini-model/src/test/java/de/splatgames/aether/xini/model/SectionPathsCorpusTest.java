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
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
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
 * Replays the committed path and name language corpus.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionPathsCorpusTest {

    /**
     * Resource directory containing the four path corpus groups.
     */
    @NotNull
    private static final Path ROOT = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/paths");

    @TestFactory
    @NotNull
    List<DynamicTest> pathCorpus() {
        final List<TestGroup> groups = List.of(
                corpus("spellings.corpus", "app.xini"),
                corpus("duplicates.corpus", "app.xini"),
                corpus("names.corpus", "app.xini"),
                corpus("ini-opaque.corpus", "app.ini"));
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
     * @return immutable generated test group
     */
    @NotNull
    private static TestGroup corpus(@NotNull final String file, @NotNull final String sourceName) {
        return Corpus.of(ROOT.resolve(file))
                .expected(input -> dump(sourceName, input))
                .errorPredicate(input -> dump(sourceName, input).lines().anyMatch(line -> line.startsWith("error ")))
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
     * Produces the literal model, section and diagnostic snapshot of one source.
     *
     * @param sourceName source name deciding language level
     * @param input exact source input
     * @return line-oriented deterministic dump
     */
    @NotNull
    private static String dump(@NotNull final String sourceName, @NotNull final String input) {
        final ModelLoads.Load load = ModelLoads.load(sourceName, input);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.append(entry.path());
            if (entry.value() != null) {
                final String text = entry.value() instanceof XiniValue.Secret ? XiniValue.MASK : entry.value().text();
                result.append(" = ").append(text);
            }
            result.append('\n');
        }
        final ArrayDeque<XiniPath> sections = new ArrayDeque<>();
        pushPathsReverse(sections, snapshot.childSections(XiniPath.root()));
        while (!sections.isEmpty()) {
            final XiniPath section = sections.pop();
            result.append("section ").append(section).append('\n');
            pushPathsReverse(sections, snapshot.childSections(section));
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

    /**
     * Pushes paths in reverse so an explicit stack performs pre-order traversal.
     *
     * @param pending path stack
     * @param paths ordered paths
     */
    private static void pushPathsReverse(@NotNull final ArrayDeque<XiniPath> pending,
                                         @NotNull final List<XiniPath> paths) {
        for (int index = paths.size() - 1; index >= 0; index--) {
            pending.push(paths.get(index));
        }
    }
}
