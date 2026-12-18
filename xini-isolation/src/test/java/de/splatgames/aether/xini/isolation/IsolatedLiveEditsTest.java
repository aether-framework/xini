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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A worker sees one state: the files with every live change applied. Reads, refusals and change events after a live
 * change are those of the host's process, with the default limits, in both modes of the first evaluation.
 *
 * <p>Every isolation is closed in the test that opened it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class IsolatedLiveEditsTest {

    /**
     * A key that depends on a live change only through a {@code local} key of an included file has the new value.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changeBehindALocalKeyIsSeen(final boolean all) {
        assertSteps(all, Map.of("input.xini", TierTranscript.HEAD + "#include 'base.xini'\n",
                        "base.xini", TierTranscript.HEAD + "[s]\nx: int = 1\nlocal y: int = ${ self.x + 1 }\n"
                                + "z: int = ${ self.y + 1 }\n"),
                List.of("get s.z", "set s.x 100", "get s.z"),
                "get s.z -> 3", "set s.x 100 -> ok", "get s.z -> 102");
    }

    /**
     * A check that depends on a live change only through a {@code local} key refuses the change.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void checkBehindALocalKeyRefuses(final boolean all) {
        assertSteps(all, Map.of("input.xini", TierTranscript.HEAD + "#include 'base.xini'\n",
                        "base.xini", TierTranscript.HEAD + "[s]\nx: int = 1\nlocal y: int = ${ self.x + 1 }\n"
                                + "w: int = ${ self.y + 1 }\ncheck ok = self.w < 10\n"),
                List.of("get s.w", "set s.x 100", "get s.w"),
                "get s.w -> 3", "set s.x 100 -> refused [s.ok]", "get s.w -> 3");
    }

    /**
     * A key inserted by a live change, and the section it opens, are listed to scripts.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void insertedKeysAreListed(final boolean all) {
        assertSteps(all, Map.of("input.xini", TierTranscript.HEAD + "[p]\nkeys = ${ root.s.keys() }\n"
                        + "sections = ${ root.s.sections() }\nhas: int = ${ if root.has(\"s.t.n\") { 1 } else { 0 } }\n"
                        + "[s]\nb: int = 1\na: int = 2\n"),
                List.of("list p.keys", "set s.n 3", "list p.keys", "list p.sections", "set s.t.n 4",
                        "list p.sections", "get p.has", "remove s.b", "set s.c 5", "list p.keys"),
                "list p.keys -> [b, a]", "set s.n 3 -> ok", "list p.keys -> [b, a, n]", "list p.sections -> []",
                "set s.t.n 4 -> ok", "list p.sections -> [t]", "get p.has -> 1", "remove s.b -> ok",
                "set s.c 5 -> ok", "list p.keys -> [a, n, c]");
    }

    /**
     * Twenty layers of five keys, each reading two keys of the layer before, are evaluated once per key after an
     * edit.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sharedKeysAreEvaluatedOnceAfterAnEdit(final boolean all) {
        assertSteps(all, Map.of("input.xini", layers(20, 5)),
                List.of("get s.k19_0", "set s.x 2", "get s.k19_4", "set s.x 5000"),
                "get s.k19_0 -> 1", "set s.x 2 -> ok", "get s.k19_4 -> 2", "set s.x 5000 -> refused [s.ok]");
    }

    /**
     * Fifty layers of ten keys with names of two hundred characters load with their check, and answer before and after
     * an edit. An answer that named everything behind each key would not fit into one message.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void manySharedKeysLoad(final boolean all) {
        final String padding = "a".repeat(200);
        final String last = "s.k" + padding + "49_7";
        assertSteps(all, Map.of("input.xini", layers(50, 10).replaceAll("\\bk(?=\\d)", "k" + padding)),
                List.of("get " + last, "set s.x 3", "get " + last),
                "get " + last + " -> 1", "set s.x 3 -> ok", "get " + last + " -> 3");
    }

    /**
     * A reload whose new files refuse a kept change behind a computed key drops that change and keeps the others.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reloadDropsOnlyTheChangeThatBreaksACheck(final boolean all) {
        assertSteps(all, Map.of("input.xini", TierTranscript.HEAD + "[s]\nx: int = 1\nother: int = 1\n"
                        + "name: string = \"a\"\ny: int = ${ self.x + 1 }\nz: int = ${ self.y + 1 }\n"
                        + "check ok = self.z < 100\n"),
                List.of("set s.other 2", "set s.x 50", "sets s.name b", "limit 20", "reload", "get s.z",
                        "get s.other", "text s.name"),
                "set s.other 2 -> ok", "set s.x 50 -> ok", "sets s.name b -> ok", "limit 20 -> ok",
                "reload -> ok dropped [s.x]", "get s.z -> 3", "get s.other -> 2", "text s.name -> b");
    }

    /**
     * A save that changes the order in which a section lists its keys runs a check that reads the listing again with
     * the next change, whether the check reads it itself or through a computed key.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void checkOfAListingRunsAgainAfterAReorderingSave(final boolean all) {
        for (final String check : List.of("self.keys()[2] != \"n\"", "self.third != \"n\"")) {
            assertSteps(all, Map.of("input.xini", TierTranscript.HEAD + "#include 'base.xini'\n[s]\ntop: int = 1\n"
                                    + "third: string = ${ self.keys()[2] }\ncheck ok = " + check + "\n",
                            "base.xini", TierTranscript.HEAD + "[s]\nx: int = 1\n"),
                    List.of("text s.third", "set s.n 1", "text s.third", "save", "text s.third", "set s.x 2"),
                    "text s.third -> x", "set s.n 1 -> ok", "text s.third -> x", "save -> ok", "text s.third -> n",
                    "set s.x 2 -> refused [s.ok]");
        }
    }

    /**
     * The message of a check that failed with a text of its own names the check and leaves the text out.
     */
    @Test
    void failedCheckIsNamed() {
        try (XiniIsolation isolation = XiniIsolation.builder().build()) {
            final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).executor(isolation).build()
                    .load(XiniSource.text("app.xini", TierTranscript.HEAD + "[s]\nx: int = 1\n"
                            + "check small = if self.x > 5 { Err(\"guest text\") } else { Ok(()) }\n"));

            assertThatThrownBy(() -> config.set("s.x", 9))
                    .hasMessageContaining("check `s.small` failed: its message stays in the worker process");
        }
    }

    /**
     * Change events name the same paths when computed keys change with the edited key, and a refused edit has none.
     *
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changeEventsAreThoseOfTheProcess(final boolean all) {
        assertSame(all, Map.of("input.xini", TierTranscript.HEAD + "[s]\nx: int = 1\ny: int = ${ self.x + 1 }\n"
                        + "z: int = ${ self.y / 10 }\ncount: int = ${ self.keys().len() }\ncheck ok = self.y < 50\n"),
                List.of("get s.y", "get s.z", "get s.count", "set s.x 2", "set s.x 30", "set s.x 60", "set s.n 1",
                        "edit s.x=4 -s.n", "reset s.x", "save", "reload"));
    }

    /**
     * Returns a file of layers over {@code s.x}, each key the mean of two keys of the layer before, with a check on
     * the last layer.
     *
     * @param layers the number of layers
     * @param width the keys of a layer
     * @return the text
     */
    @NotNull
    private static String layers(final int layers, final int width) {
        final StringBuilder text = new StringBuilder(TierTranscript.HEAD).append("[s]\nx: int = 1\n");
        for (int layer = 0; layer < layers; layer++) {
            for (int index = 0; index < width; index++) {
                text.append('k').append(layer).append('_').append(index).append(": int = ${ ");
                if (layer == 0) {
                    text.append("self.x");
                } else {
                    text.append("(self.k").append(layer - 1).append('_').append(index).append(" + self.k")
                            .append(layer - 1).append('_').append((index + 1) % width).append(") / 2");
                }
                text.append(" }\n");
            }
        }
        return text.append("check ok = self.k").append(layers - 1).append("_0 < 1000\n").toString();
    }

    /**
     * Runs the steps in process and in a worker and compares both with the expected lines, events left out.
     *
     * @param all whether the worker evaluates every key after the first request
     * @param files the files
     * @param steps the steps
     * @param expected the expected line of every step
     */
    private static void assertSteps(final boolean all, @NotNull final Map<String, String> files,
                                    @NotNull final List<String> steps, @NotNull final String... expected) {
        final List<String> inProcess = assertSame(all, files, steps);
        assertThat(inProcess.stream().map(line -> line.replaceAll(" \\{.*", "")).toList()).containsExactly(expected);
    }

    /**
     * Runs the steps in process and in a worker and compares the transcripts.
     *
     * @param all whether the worker evaluates every key after the first request
     * @param files the files
     * @param steps the steps
     * @return the transcript
     */
    @NotNull
    private static List<String> assertSame(final boolean all, @NotNull final Map<String, String> files,
                                           @NotNull final List<String> steps) {
        final List<String> inProcess = TierTranscript.of(ScriptExecutorFactory.inProcess(), files, steps);
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkers(1)).evaluateAllAfterLoad(all).build()) {
            assertThat(TierTranscript.of(isolation, files, steps)).isEqualTo(inProcess);
        }
        return inProcess;
    }
}
