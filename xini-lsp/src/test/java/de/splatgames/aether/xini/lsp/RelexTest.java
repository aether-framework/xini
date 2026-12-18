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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Exercises the registered restartable lexer through verified incremental IDE revisions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RelexTest {

    /**
     * Maximum edited corpus length retained by the sequential generator.
     */
    private static final int MAX_LENGTH = 4_096;

    /**
     * Reproducible edit count applied to each corpus.
     */
    private static final int EDIT_COUNT = 2_000;

    /**
     * Stateful and structural fragments used for insertions.
     */
    @NotNull
    private static final List<String> FRAGMENTS = List.of(
            "#include 'base.xini'\n", "#define A\n", "[section]\n", "unit ", "script {", "${", "}",
            "\"\"\"", "'", "#if A\n", "#endif\n", "=", ":", "\n", "\r\n", "x", "1", " ");

    /**
     * Header-heavy, unit and script corpora exercised independently.
     */
    @NotNull
    private static final List<String> CORPORA = List.of(
            "#xini 1\n#define A\n#include 'base.xini'\n#include 'local.xini'\n[app]\nx = 1\n",
            "#xini 1\npub unit Ticks: long { tick = 1, second = 20tick }\n[game]\ntime: Ticks = 2second\n",
            "#xini 1\n#scripts allow\nscript { let x = 1; }\nfn f(a: int) = a + 1\nx = ${ f(2) }\n");

    /**
     * Applies bounded reproducible insertions and deletions with verification enabled on every revision.
     */
    @Test
    @Timeout(60)
    @DisplayName("two thousand edits per corpus preserve full-tokenization equivalence")
    void twoThousandEditsPerCorpusPreserveFullTokenizationEquivalence() {
        final SplittableRandom random = new SplittableRandom(Seed.forTest("RelexTest"));
        for (int corpusIndex = 0; corpusIndex < CORPORA.size(); corpusIndex++) {
            String current = CORPORA.get(corpusIndex);
            try (XiniAnalysis fixture = XiniAnalysis.open(
                    "file:///relex-" + corpusIndex + ".xini", current)) {
                for (int editIndex = 0; editIndex < EDIT_COUNT; editIndex++) {
                    final GeneratedEdit edit = nextEdit(current, random);
                    final String next = edit.applyTo(current);
                    fixture.update(next, List.of(new TextReplacement(
                            TextRange.of(edit.start(), edit.end()), edit.replacement())));
                    final Analysis analysis = fixture.analysis();
                    assertNotNull(analysis.query(IdeQueries.TOKENS, fixture.file(), Cancellation.NONE));
                    assertNoFrameworkDiagnostics(analysis.diagnostics(fixture.file(), Cancellation.NONE),
                            corpusIndex, editIndex, edit);
                    current = next;
                }
            }
        }
    }

    /**
     * Explicitly verifies insertion and deletion at the header/body restart boundary.
     */
    @Test
    @Timeout(60)
    @DisplayName("header body boundary edits do not diverge")
    void headerBodyBoundaryEditsDoNotDiverge() {
        final String initial = "#xini 1\n#define A\n[app]\nx = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///boundary.xini", initial)) {
            final int boundary = initial.indexOf('[');
            final String inserted = initial.substring(0, boundary)
                    + "#include 'base.xini'\n" + initial.substring(boundary);
            fixture.update(inserted, List.of(new TextReplacement(
                    TextRange.of(boundary, boundary), "#include 'base.xini'\n")));
            assertVerified(fixture);

            final int bracket = inserted.indexOf('[');
            final String deleted = inserted.substring(0, bracket) + inserted.substring(bracket + 1);
            fixture.update(deleted, List.of(new TextReplacement(TextRange.of(bracket, bracket + 1), "")));
            assertVerified(fixture);
        }
    }

    /**
     * Creates one bounded insertion or non-empty deletion.
     *
     * @param text current complete text
     * @param random deterministic random source
     * @return one valid replacement over {@code text}
     */
    @NotNull
    private static GeneratedEdit nextEdit(@NotNull final String text, @NotNull final SplittableRandom random) {
        final boolean insert = text.isEmpty() || (text.length() < MAX_LENGTH && random.nextBoolean());
        if (insert) {
            final int offset = random.nextInt(text.length() + 1);
            return new GeneratedEdit(offset, offset, FRAGMENTS.get(random.nextInt(FRAGMENTS.size())));
        }
        final int start = random.nextInt(text.length());
        final int maximum = Math.min(8, text.length() - start);
        final int end = start + 1 + random.nextInt(maximum);
        return new GeneratedEdit(start, end, "");
    }

    /**
     * Forces token verification and checks the resulting diagnostic stream.
     *
     * @param fixture open analysis fixture
     */
    private static void assertVerified(@NotNull final XiniAnalysis fixture) {
        final Analysis analysis = fixture.analysis();
        assertNotNull(analysis.query(IdeQueries.TOKENS, fixture.file(), Cancellation.NONE));
        assertNoFrameworkDiagnostics(analysis.diagnostics(fixture.file(), Cancellation.NONE), 0, 0,
                new GeneratedEdit(0, 0, ""));
    }

    /**
     * Fails with reproducible edit coordinates when a host diagnostic has a framework code.
     *
     * @param diagnostics current file diagnostics
     * @param corpusIndex corpus index
     * @param editIndex edit index
     * @param edit replacement that produced the revision
     */
    private static void assertNoFrameworkDiagnostics(@NotNull final List<FileDiagnostic> diagnostics,
                                                     final int corpusIndex,
                                                     final int editIndex,
                                                     @NotNull final GeneratedEdit edit) {
        for (final FileDiagnostic item : diagnostics) {
            final DiagnosticCode code = item.diagnostic().code();
            if (code != null && code.id().startsWith("AN")) {
                fail("framework diagnostic after corpus " + corpusIndex + " edit " + editIndex + ": "
                        + edit + " -> " + code.id());
            }
        }
    }
}
