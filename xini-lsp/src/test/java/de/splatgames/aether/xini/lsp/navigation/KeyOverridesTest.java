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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests which keys of a document override another occurrence and which are overridden.
 *
 * <p>Answers are compared as lines of the form {@code name start..end | overrides | overriddenBy}, with each place as
 * {@code file:start..end}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class KeyOverridesTest {

    /**
     * Folder of the fixtures.
     */
    private static final String FOLDER = "file:///w/";

    /**
     * The first line of a file, eight characters long.
     */
    private static final String HEAD = "#xini 1\n";

    /**
     * The value of the secret keys.
     */
    private static final String MARKER = "MARKERq7";

    @Test
    @DisplayName("a chain of three files is seen whole from the lowest, the middle and the highest file")
    void chainOfThree() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "low.xini", HEAD + "x = 1\n")
                .put(FOLDER + "mid.xini", HEAD + "#include 'low.xini'\nx = 2\n")
                .put(FOLDER + "top.xini", HEAD + "#include 'mid.xini'\nx = 3\n");

        assertThat(answer("low.xini", HEAD + "x = 1\n", disk, "mid.xini", "top.xini")).containsExactly(
                "complete", "x 8..9 |  | mid.xini:28..29 top.xini:28..29");
        assertThat(answer("mid.xini", HEAD + "#include 'low.xini'\nx = 2\n", disk, "low.xini", "top.xini"))
                .containsExactly("complete", "x 28..29 | low.xini:8..9 | top.xini:28..29");
        assertThat(answer("top.xini", HEAD + "#include 'mid.xini'\nx = 3\n", disk, "low.xini", "mid.xini"))
                .containsExactly("complete", "x 28..29 | mid.xini:28..29 low.xini:8..9 | ");
    }

    @Test
    @DisplayName("overrides in files that do not include each other are merged, a shared one is listed once")
    void twoRoots() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "shared.xini", HEAD + "#include 'base.xini'\nx = 2\n")
                .put(FOLDER + "b.xini", HEAD + "#include 'shared.xini'\nx = 3\n")
                .put(FOLDER + "a.xini", HEAD + "#include 'shared.xini'\nx = 4\n");

        assertThat(answer("base.xini", HEAD + "x = 1\ny = 1\n", disk, "b.xini", "a.xini", "b.xini", "base.xini"))
                .containsExactly("complete", "x 8..9 |  | shared.xini:29..30 a.xini:31..32 b.xini:31..32");
    }

    @Test
    @DisplayName("an including file that sees both orders them, not the document's own load")
    void diamond() {
        final String right = HEAD + "#include 'd.xini'\nx = 3\n";
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "d.xini", HEAD + "x = 1\n")
                .put(FOLDER + "l.xini", HEAD + "#include 'd.xini'\nx = 2\n")
                .put(FOLDER + "r.xini", right)
                .put(FOLDER + "t.xini", HEAD + "#include 'l.xini'\n#include 'r.xini'\n");

        assertThat(answer("r.xini", right, disk, "t.xini"))
                .containsExactly("complete", "x 26..27 | l.xini:26..27 d.xini:8..9 | ");
    }

    @Test
    @DisplayName("across including files the order is by their address, then by distance within one")
    void stableOrderAcrossRoots() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "a.xini", HEAD + "#include 'base.xini'\nx = 2\n")
                .put(FOLDER + "b.xini", HEAD + "#include 'base.xini'\n#include 'a.xini'\nx = 3\n")
                .put(FOLDER + "c.xini", HEAD + "#include 'base.xini'\n#include 'z.xini'\n#include 'a.xini'\n")
                .put(FOLDER + "z.xini", HEAD + "x = 5\n");
        final String[] expected = {"complete",
                "x 8..9 |  | a.xini:29..30 b.xini:47..48 z.xini:8..9"};

        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "a.xini", "b.xini", "c.xini"))
                .containsExactly(expected);
        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "c.xini", "b.xini", "a.xini"))
                .containsExactly(expected);
    }

    @Test
    @DisplayName("only the branch that a condition takes is in a chain")
    void conditionBranches() {
        for (final boolean taken : new boolean[] {true, false}) {
            final MapFileLoader disk = new MapFileLoader().put(FOLDER + "branch.xini",
                    HEAD + "#include 'base.xini'\n#if " + taken + "\nx = 2\n#else\nx = 3\n#endif\n");

            assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "branch.xini")).as("#if %s", taken)
                    .containsExactly("complete", "x 8..9 |  | branch.xini:" + (taken ? "38..39" : "51..52"));
        }
    }

    @Test
    @DisplayName("an including file in an include cycle does not reverse the order that the document's own load gives")
    void includeCycle() {
        final String b = HEAD + "#include 'c.xini'\nx = 2\n";
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "b.xini", b)
                .put(FOLDER + "c.xini", HEAD + "#include 'b.xini'\nx = 3\n");

        assertThat(answer("b.xini", b, disk, "c.xini")).containsExactly("complete", "x 26..27 | c.xini:26..27 | ");
        assertThat(answer("b.xini", b, disk)).containsExactly("complete", "x 26..27 | c.xini:26..27 | ");
    }

    @Test
    @DisplayName("an occurrence that one including file puts below and another above counts as overriding")
    void rootsThatDisagree() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "z.xini", HEAD + "x = 5\n")
                .put(FOLDER + "a.xini", HEAD + "#include 'z.xini'\n#include 'base.xini'\n")
                .put(FOLDER + "b.xini", HEAD + "#include 'base.xini'\n#include 'z.xini'\n");
        final String[] expected = {"complete", "x 8..9 |  | z.xini:8..9"};

        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "a.xini", "b.xini")).containsExactly(expected);
        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "b.xini", "a.xini")).containsExactly(expected);
    }

    @Test
    @DisplayName("a file with a modifier that does not exist answers for the keys that were read")
    void brokenFilesWithUnknownModifiers() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\ngeheim pw HUNTER2 = 1\nx = 2\n");
        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "top.xini"))
                .containsExactly("complete", "x 8..9 |  | top.xini:51..52");
    }

    @Test
    @DisplayName("an including file costs what it contributes, not the size of the document")
    void rootsCostTheirOwnSize() {
        final MapFileLoader disk = new MapFileLoader();
        final String[] roots = new String[64];
        for (int index = 0; index < roots.length; index++) {
            roots[index] = "r" + (100 + index) + ".xini";
            disk.put(FOLDER + roots[index], HEAD + "#include 'base.xini'\nk10000 = 2\n");
        }
        try (Fixture fixture = new Fixture("base.xini", HEAD + keys(5_000), disk)) {
            final AtomicInteger polls = new AtomicInteger();
            final Cancellation counting = () -> {
                polls.incrementAndGet();
                return false;
            };
            fixture.keeps = true;
            fixture.compute(true, Cancellation.none(), roots);
            fixture.compute(true, counting);
            final int alone = polls.getAndSet(0);
            fixture.compute(true, counting, roots);
            assertThat(polls.get()).isLessThan(alone + 64 * 100);
        }
    }

    @Test
    @DisplayName("a local key, a branch not taken and a refused override are in no chain")
    void notInTheChain() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "local.xini", HEAD + "#include 'base.xini'\nlocal x = 2\n")
                .put(FOLDER + "branch.xini", HEAD + "#include 'base.xini'\n#if false\nx = 2\n#endif\n")
                .put(FOLDER + "refused.xini", HEAD + "#include 'fixed.xini'\nx = 2\n")
                .put(FOLDER + "fixed.xini", HEAD + "final x = 1\n")
                .put(FOLDER + "base.xini", HEAD + "x = 1\n");

        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "local.xini", "branch.xini"))
                .containsExactly("complete");
        assertThat(answer("fixed.xini", HEAD + "final x = 1\n", disk, "refused.xini")).containsExactly("complete");
        assertThat(answer("refused.xini", HEAD + "#include 'fixed.xini'\nx = 2\n", disk)).containsExactly("complete");
        assertThat(answer("local.xini", HEAD + "#include 'base.xini'\nlocal x = 2\n", disk))
                .containsExactly("complete");
    }

    @Test
    @DisplayName("an unsaved text wins over the text on disk, in the document and in an including file")
    void unsavedTexts() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "base.xini", HEAD + "old = 1\n")
                .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\nold = 2\n");
        try (Fixture fixture = new Fixture("base.xini", HEAD + "x = 1\n", disk)) {
            assertThat(fixture.answer(true, "top.xini")).containsExactly("complete");
            fixture.analysis.overlay(FOLDER + "top.xini", HEAD + "#include 'base.xini'\nx = 2\n");
            assertThat(fixture.answer(true, "top.xini")).containsExactly(
                    "complete", "x 8..9 |  | top.xini:29..30");
        }
    }

    @Test
    @DisplayName("a key that is written twice in one file overrides itself")
    void repeatedInOneFile() {
        assertThat(answer("a.ini", "[s]\nx = 1\nx = 2\nx = 3\n", new MapFileLoader())).containsExactly("complete",
                "s.x 4..5 |  | a.ini:10..11 a.ini:16..17",
                "s.x 10..11 | a.ini:4..5 | a.ini:16..17",
                "s.x 16..17 | a.ini:10..11 a.ini:4..5 | ");
    }

    @Test
    @DisplayName("a key that is written twice in one XINI file is an error and overrides nothing")
    void repeatedInOneXiniFile() {
        final String text = HEAD + "x = 1\nx = 2\n";
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\nx = 3\n");

        assertThat(answer("base.xini", text, new MapFileLoader())).containsExactly("complete");
        assertThat(answer("base.xini", text, disk, "top.xini")).containsExactly("complete",
                "x 8..9 |  | top.xini:29..30", "x 14..15 |  | top.xini:29..30");
    }

    @Test
    @DisplayName("a place is the last part of the written name, with its quotes")
    void lastPartOfTheName() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\n[world]\n\"respawn\" = 2\n");

        assertThat(answer("base.xini", HEAD + "world.respawn = 1\n", disk, "top.xini")).containsExactly(
                "complete", "world.respawn 14..21 |  | top.xini:37..46");
    }

    @Test
    @DisplayName("roots that are missing, broken, unrelated or part of a cycle do no harm")
    void unusableRoots() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "other.xini", HEAD + "x = 9\n")
                .put(FOLDER + "cycle.xini", HEAD + "#include 'base.xini'\nx = 2\n")
                .put(FOLDER + "open.xini", HEAD + "#include 'base.xini'\nx = 3\n[\n");

        assertThat(answer("base.xini", HEAD + "x = 1\n", disk, "missing.xini", "other.xini", "open.xini"))
                .containsExactly("complete", "x 8..9 |  | open.xini:29..30");
        assertThat(answer("base.xini", HEAD + "#include 'cycle.xini'\nx = 1\n", disk, "cycle.xini"))
                .first().isEqualTo("complete");
        assertThat(answer("base.xini", "", disk, "cycle.xini")).containsExactly("complete");
    }

    @Test
    @DisplayName("a secret key answers like any other key")
    void secretKeys() {
        final String base = HEAD + "secret pw = \"" + MARKER + "\"\n";
        final MapFileLoader disk = new MapFileLoader().put(FOLDER + "base.xini", base).put(FOLDER + "top.xini",
                HEAD + "#include 'base.xini'\noverride secret pw = \"" + MARKER + "2\"\n");
        try (Fixture fixture = new Fixture("base.xini", base, disk)) {
            assertThat(fixture.answer(true, "top.xini")).containsExactly(
                    "complete", "pw 15..17 |  | top.xini:45..47");
        }
    }

    @Test
    @DisplayName("a broken file with a secret or a misspelled one keeps its relations")
    void brokenFilesWithSecrets() {
        final String[] broken = {
                HEAD + "x = 1\nsecret password " + MARKER + "\n",
                HEAD + "x = 1\nsecret pw = \"\n",
                HEAD + "x = 1\nsecrte pw = \"" + MARKER + "\"\n"};
        for (final String text : broken) {
            final MapFileLoader disk = new MapFileLoader()
                    .put(FOLDER + "bad.xini", text)
                    .put(FOLDER + "over.xini", HEAD + "#include 'bad.xini'\nx = 2\n");
            assertThat(answer("bad.xini", text, disk, "over.xini")).as(text)
                    .containsExactly("complete", "x 8..9 |  | over.xini:28..29");
            assertThat(answer("over.xini", HEAD + "#include 'bad.xini'\nx = 2\n", disk)).as(text)
                    .containsExactly("complete", "x 28..29 | bad.xini:8..9 | ");
        }
    }

    @Test
    @DisplayName("a broken document keeps its relations")
    void brokenDocument() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\nx = 2\n");
        assertThat(answer("base.xini", HEAD + "x = 1\nnames = [\"a\n", disk, "top.xini"))
                .containsExactly("complete", "x 8..9 |  | top.xini:29..30");
    }

    @Test
    @DisplayName("one hundred occurrences per direction are complete, one more is cut and reported")
    void occurrenceBound() {
        for (final int extra : new int[] {0, 1}) {
            final String text = "x = 1\n".repeat(101 + extra);
            try (Fixture fixture = new Fixture("a.ini", text, new MapFileLoader())) {
                final KeyOverrides found = fixture.compute(true, Cancellation.none());
                assertThat(found.complete()).isEqualTo(extra == 0);
                assertThat(found.keys()).hasSize(101 + extra);
                assertThat(found.keys().getFirst().overriddenBy()).hasSize(100)
                        .startsWith(new FileRange(fixture.analysis.file(), TextRange.of(6, 7)))
                        .endsWith(new FileRange(fixture.analysis.file(), TextRange.of(600, 601)));
                assertThat(found.keys().getLast().overrides()).hasSize(100);
            }
        }
    }

    @Test
    @DisplayName("one thousand keys are complete, one more is cut and reported")
    void keyBound() {
        for (final int extra : new int[] {0, 1}) {
            final String keys = keys(1_000 + extra);
            final MapFileLoader disk = new MapFileLoader()
                    .put(FOLDER + "top.xini", HEAD + "#include 'base.xini'\n" + keys);
            try (Fixture fixture = new Fixture("base.xini", HEAD + "alone = 1\n" + keys, disk)) {
                final KeyOverrides found = fixture.compute(true, Cancellation.none(), "top.xini");
                assertThat(found.complete()).isEqualTo(extra == 0);
                assertThat(found.keys()).hasSize(1_000);
                assertThat(found.keys().getFirst().name()).isEqualTo("k10000");
                assertThat(found.keys().getLast().name()).isEqualTo("k10999");
            }
        }
    }

    @Test
    @DisplayName("sixty-four including files are loaded, one more is left out and reported")
    void rootBound() {
        final MapFileLoader disk = new MapFileLoader();
        final String[] roots = new String[65];
        for (int index = 0; index < roots.length; index++) {
            roots[index] = "r" + (100 + index) + ".xini";
            disk.put(FOLDER + roots[index], HEAD + "#include 'base.xini'\nx = 2\n");
        }
        try (Fixture fixture = new Fixture("base.xini", HEAD + "x = 1\n", disk)) {
            final KeyOverrides all = fixture.compute(true, Cancellation.none(), List.of(roots).subList(0, 64)
                    .toArray(String[]::new));
            assertThat(all.complete()).isTrue();
            assertThat(all.keys().getFirst().overriddenBy()).hasSize(64);
            final KeyOverrides cut = fixture.compute(true, Cancellation.none(), roots);
            assertThat(cut.complete()).isFalse();
            assertThat(cut.keys()).isEqualTo(all.keys());
        }
    }

    @Test
    @DisplayName("a search that was cut before makes the answer incomplete")
    void incompleteSearch() {
        try (Fixture fixture = new Fixture("a.ini", "x = 1\nx = 2\n", new MapFileLoader())) {
            assertThat(fixture.answer(false)).containsExactly("cut",
                    "x 0..1 |  | a.ini:6..7", "x 6..7 | a.ini:0..1 | ");
        }
    }

    @Test
    @DisplayName("a cancelled call throws, wherever it is, and the next call answers as before")
    void cancellation() {
        final MapFileLoader disk = new MapFileLoader()
                .put(FOLDER + "a.xini", HEAD + "#include 'base.xini'\n" + keys(1_500))
                .put(FOLDER + "b.xini", HEAD + "#include 'base.xini'\nk10000 = 3\n");
        try (Fixture fixture = new Fixture("base.xini", HEAD + keys(1_500), disk)) {
            fixture.keeps = true;
            final KeyOverrides expected = fixture.compute(true, Cancellation.none(), "a.xini", "b.xini");
            final AtomicInteger polls = new AtomicInteger();
            assertThat(fixture.compute(true, () -> {
                polls.incrementAndGet();
                return false;
            }, "a.xini", "b.xini")).isEqualTo(expected);
            final int total = polls.get();
            assertThat(total).isGreaterThan(8);
            for (int trip = 0; trip < total - 1; trip += Math.max(1, total / 16)) {
                final int bound = trip;
                final AtomicInteger seen = new AtomicInteger();
                assertThatThrownBy(() -> fixture.compute(true, () -> seen.incrementAndGet() > bound,
                        "a.xini", "b.xini")).as("trip after %d", bound).isInstanceOf(CancelledException.class);
            }
            assertThat(fixture.compute(true, Cancellation.none(), "a.xini", "b.xini")).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("twice the entries need at most about twice the polls, for many keys and for one repeated key")
    void growsLinearly() {
        for (final boolean repeated : new boolean[] {false, true}) {
            final int once = polls(repeated, 20_000);
            final int twice = polls(repeated, 40_000);
            assertThat(once).isGreaterThan(20);
            assertThat(twice).as("polls for %d", once).isLessThan(once * 5 / 2);
        }
    }

    @Test
    @DisplayName("null arguments are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> KeyOverrides.of(null, List.of(), true, () -> false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new KeyOverrides(true, null)).isInstanceOf(NullPointerException.class);
        assertThat(KeyOverrides.EMPTY).isEqualTo(new KeyOverrides(true, List.of()));
    }

    /**
     * Counts the cancellation polls of a warm call.
     *
     * @param repeated whether one key is repeated instead of many keys being written once
     * @param entries number of entries
     * @return the number of polls
     */
    private static int polls(final boolean repeated, final int entries) {
        final String text = repeated ? "x = 1\n".repeat(entries) : keys(entries);
        try (Fixture fixture = new Fixture("a.ini", text, new MapFileLoader())) {
            fixture.keeps = true;
            fixture.compute(true, Cancellation.none());
            assertThat(fixture.held).hasSize(1);
            final AtomicInteger polls = new AtomicInteger();
            fixture.compute(true, () -> {
                polls.incrementAndGet();
                return false;
            });
            return polls.get();
        }
    }

    /**
     * Writes keys with different names of the same length.
     *
     * @param count number of keys
     * @return the entries, from {@code k10000} on
     */
    @NotNull
    private static String keys(final int count) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append('k').append(10_000 + index).append(" = 1\n");
        }
        return text.toString();
    }

    /**
     * Answers for one document with a complete search.
     *
     * @param document name of the open document
     * @param text its text
     * @param disk the files on disk
     * @param roots names of the candidates
     * @return the rendered answer
     */
    @NotNull
    private static List<String> answer(@NotNull final String document, @NotNull final String text,
                                       @NotNull final MapFileLoader disk, @NotNull final String... roots) {
        try (Fixture fixture = new Fixture(document, text, disk)) {
            return fixture.answer(true, roots);
        }
    }

    /**
     * An open document whose highlight request computes the relations.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Fixture implements AutoCloseable {

        /**
         * The open document.
         */
        @NotNull
        private final XiniAnalysis analysis;

        /**
         * The names of the files seen in this fixture.
         */
        @NotNull
        private final Map<FileId, String> names = new HashMap<>();

        /**
         * The candidates of the next call.
         */
        @NotNull
        private List<VfsPath> roots = List.of();

        /**
         * Whether the candidates of the next call are complete.
         */
        private boolean searched;

        /**
         * The answers so far.
         */
        @NotNull
        private final List<KeyOverrides> answers = new ArrayList<>();

        /**
         * Whether the next call keeps the loads of the open document and of its candidates.
         */
        private boolean keeps;

        /**
         * The kept loads. The server holds their states softly, so a full heap could take one at any moment, and the
         * next call would load everything again. A state is kept here before the call that fills it: afterwards would
         * be too late, because the heap could take it in between.
         */
        @NotNull
        private final List<XiniEditorLoad> held = new ArrayList<>();

        /**
         * Opens a document.
         *
         * @param document name of the document
         * @param text its text
         * @param disk the files on disk
         */
        private Fixture(@NotNull final String document, @NotNull final String text,
                        @NotNull final MapFileLoader disk) {
            this.analysis = XiniAnalysis.open(FOLDER + document, text,
                    XiniLanguageFeatures.builder(XiniParseOptions.defaults()).documentHighlights((context, _) -> {
                        if (this.keeps) {
                            this.keeps = false;
                            this.keep(XiniEditorLoad.openForHelp(context));
                            this.roots.forEach(root -> this.keep(XiniEditorLoad.openForHelp(context, root)));
                        }
                        this.answers.add(KeyOverrides.of(context, this.roots, this.searched, () -> false));
                        return List.of();
                    }).build(), disk);
        }

        /**
         * Holds the state of a load and hands it back, so that the next request for the same file takes it.
         *
         * @param load an open load
         */
        private void keep(@NotNull final XiniEditorLoad load) {
            try (load) {
                this.held.add(load);
            }
        }

        /**
         * Computes the relations.
         *
         * @param complete whether the search was complete
         * @param cancellation the token of the call
         * @param candidates names of the candidates
         * @return the relations
         */
        @NotNull
        private KeyOverrides compute(final boolean complete, @NotNull final Cancellation cancellation,
                                     @NotNull final String... candidates) {
            this.searched = complete;
            this.roots = List.of(candidates).stream().map(name -> VfsPath.of(FOLDER + name)).toList();
            this.answers.clear();
            this.analysis.analysis().documentHighlights(new FilePosition(this.analysis.file(), 0), cancellation);
            assertThat(this.answers).hasSize(1);
            return this.answers.getFirst();
        }

        /**
         * Computes and renders the relations.
         *
         * @param complete whether the search was complete
         * @param candidates names of the candidates
         * @return {@code complete} or {@code cut}, then one line per key
         */
        @NotNull
        private List<String> answer(final boolean complete, @NotNull final String... candidates) {
            final KeyOverrides found = this.compute(complete, Cancellation.none(), candidates);
            for (final String name : List.of("low.xini", "mid.xini", "top.xini", "shared.xini", "base.xini",
                    "a.xini", "b.xini", "z.xini", "a.ini", "open.xini", "cycle.xini", "bad.xini", "badtop.xini",
                    "over.xini", "d.xini", "l.xini", "r.xini", "t.xini", "fixed.xini", "refused.xini",
                    "local.xini", "branch.xini", "c.xini")) {
                this.names.put(this.analysis.file(FOLDER + name), name);
            }
            final List<String> lines = new ArrayList<>();
            lines.add(found.complete() ? "complete" : "cut");
            for (final KeyOverrides.Key key : found.keys()) {
                assertThat(key.range().file()).isEqualTo(this.analysis.file());
                lines.add(key.name() + " " + range(key.range()) + " | " + this.places(key.overrides()) + " | "
                        + this.places(key.overriddenBy()));
            }
            return lines;
        }

        /**
         * Renders places.
         *
         * @param places the places
         * @return the places, separated by spaces
         */
        @NotNull
        private String places(@NotNull final List<FileRange> places) {
            return String.join(" ", places.stream()
                    .map(place -> this.names.get(place.file()) + ":" + range(place)).toList());
        }

        /**
         * Renders the range of a place.
         *
         * @param place the place
         * @return start and end
         */
        @NotNull
        private static String range(@NotNull final FileRange place) {
            return place.range().start() + ".." + place.range().end();
        }

        /**
         * Closes the document.
         */
        @Override
        public void close() {
            this.analysis.close();
        }
    }
}
