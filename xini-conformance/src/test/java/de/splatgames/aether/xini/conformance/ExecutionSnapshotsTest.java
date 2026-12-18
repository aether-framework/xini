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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the forms of the execution snapshots and that none of them shows a secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExecutionSnapshotsTest {

    /**
     * Header that requests running scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A value, a value read through another key, a trap and plain data.
     */
    private static final String PLAIN = ALLOW + """
            [a]
            d = 5
            x: int = ${ 1 + 2 }
            y: int = ${ self.x * 2 }
            z: int = ${ 1 / 0 }
            """;

    /**
     * Opens a run of one corpus file.
     *
     * @param text text of the file
     * @return the run
     */
    @NotNull
    static ScriptRun run(@NotNull final String text) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(ScriptLoad.CORPUS_FILE, text.getBytes(StandardCharsets.UTF_8));
        return ScriptRun.of(files, ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST,
                ExecutionTier.CLOSURE);
    }

    /**
     * Values print type and text, a trap its code and key chain, in snapshot order.
     */
    @Test
    @DisplayName("results print a value as type and text and a trap as code and key chain")
    void resultsForms() {
        try (ScriptRun run = run(PLAIN)) {
            assertThat(ExecutionSnapshots.results(run)).isEqualTo("""
                    a.x = int 3
                    a.y = int 6
                    a.z ! XINI3002 [a.z]
                    """);
        }
    }

    /**
     * The calls of the host follow the keys, each in the form of a key.
     */
    @Test
    @DisplayName("results list the host calls after the keys as call lines in the forms of a key")
    void resultsCalls() {
        final CaseHost host = CaseHost.parse(Json.parse("""
                {"ceiling":"allow","calls":[
                  {"function":"m.twice","arguments":[3]},
                  {"function":"m.half","arguments":[0]},
                  {"function":"m.name","arguments":["a\\tb"]}]}
                """), "fixture");
        final String file = """
                #xini 1
                #scripts allow
                [m]
                fn twice(n: int) -> int = n * 2
                fn half(n: int) -> int = 10 / n
                fn name(t: string) -> string = t
                v: int = ${ self.twice(1) }
                """;
        try (ScriptRun run = ScriptRun.of(Map.of(ScriptLoad.CORPUS_FILE, file.getBytes(StandardCharsets.UTF_8)),
                ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, host, ExecutionTier.CLOSURE)) {
            final String rule = """
                    m.v = int 2
                    call m.twice(3) = int 6
                    call m.half(0) ! XINI3002 [m.half]
                    call m.name("a\\tb") = string a\\tb
                    """;
            assertThat(ExecutionSnapshots.results(run)).isEqualTo(rule);
        }
    }

    /**
     * The checks follow the keys, each as passed or failed with the code of its failure.
     */
    @Test
    @DisplayName("results list the checks after the keys as passed or failed with a code")
    void resultsChecks() {
        final String file = """
                #xini 1
                #scripts allow
                [a]
                n: int = 3
                v: int = ${ self.n + 1 }
                check positive = self.n > 0
                check small = self.n < 2
                check guarded = if self.n > 2 { Err("too big") } else { Ok(()) }
                check broken = 1 / (self.n - 3) > 0
                """;
        try (ScriptRun run = run(file)) {
            assertThat(ExecutionSnapshots.results(run)).isEqualTo("""
                    a.v = int 4
                    check a.positive pass
                    check a.small fail XINI3022
                    check a.guarded fail XINI3022
                    check a.broken fail XINI3002
                    """);
        }
    }

    /**
     * A file without scripts gives an empty snapshot.
     */
    @Test
    @DisplayName("results of a file without script forms and of an empty file are empty")
    void resultsEmpty() {
        try (ScriptRun run = run("[a]\nb = 1\n")) {
            assertThat(ExecutionSnapshots.results(run)).isEmpty();
        }
        try (ScriptRun run = run("")) {
            assertThat(ExecutionSnapshots.results(run)).isEmpty();
        }
    }

    /**
     * A file that does not request running lists its computed keys as not run.
     */
    @Test
    @DisplayName("results list the computed keys of a file that does not allow scripts as not run")
    void resultsDenied() {
        try (ScriptRun run = run("#xini 1\n[a]\nx: int = ${ 1 + 2 }\n")) {
            assertThat(ExecutionSnapshots.results(run)).isEqualTo("a.x - not run\n");
        }
    }

    /**
     * A secret outcome is masked as a whole, and two secrets give equal texts.
     */
    @Test
    @DisplayName("results, counts and memo mask a secret and are equal for two different secrets")
    void secretsMasked() {
        final String first = secret("hunter2");
        final String second = secret("correct horse battery staple");
        try (ScriptRun one = run(first); ScriptRun two = run(second)) {
            final String results = ExecutionSnapshots.results(one);
            assertThat(results).isEqualTo("s.len = ***\ns.trap ! XINI3002 ***\n");
            assertThat(results).doesNotContain("hunter2");
            assertThat(ExecutionSnapshots.results(two)).isEqualTo(results);
            final String counts = ExecutionSnapshots.counts(one);
            assertThat(counts).isEqualTo("s.len ***\ns.trap ***\n");
            assertThat(ExecutionSnapshots.counts(two)).isEqualTo(counts);
        }
        try (ScriptRun one = run(first); ScriptRun two = run(second)) {
            final String memo = ExecutionSnapshots.memo(one, ExecutionSnapshots.defaultSteps(one), Map.of());
            assertThat(memo).doesNotContain("hunter2");
            assertThat(ExecutionSnapshots.memo(two, ExecutionSnapshots.defaultSteps(two), Map.of())).isEqualTo(memo);
        }
    }

    /**
     * Counts print every counter but the elapsed time.
     */
    @Test
    @DisplayName("counts print steps, depth, units and output per computed key and are equal on two loads")
    void countsForm() {
        try (ScriptRun one = run(PLAIN); ScriptRun two = run(PLAIN)) {
            final String counts = ExecutionSnapshots.counts(one);
            assertThat(counts.lines().toList()).hasSize(3)
                    .allMatch(line -> line.matches("a\\.[xyz] steps=\\d+ depth=\\d+ units=\\d+ output=\\d+"));
            assertThat(counts).doesNotContain("elapsed");
            assertThat(ExecutionSnapshots.counts(two)).isEqualTo(counts);
        }
    }

    /**
     * Memo starts at zero, evaluates on the first read only, and leaves an unread failing key alone.
     */
    @Test
    @DisplayName("memo starts with no evaluation, keeps values and leaves unread keys unevaluated")
    void memoForm() {
        try (ScriptRun run = run(PLAIN)) {
            final XiniPath x = XiniPath.parse("a.x");
            assertThat(ExecutionSnapshots.memo(run, List.of(new MemoStep.Read(x), new MemoStep.Read(x)), Map.of()))
                    .isEqualTo("""
                            evaluations total=0
                            read a.x
                            a.x = int 3
                            evaluations a.x=1
                            hits
                            read a.x
                            a.x = int 3
                            evaluations a.x=1
                            hits a.x=1
                            """);
        }
    }

    /**
     * Control characters of a value are escaped.
     */
    @Test
    @DisplayName("escape keeps a value on one line")
    void escapes() {
        assertThat(ExecutionSnapshots.escape("a\\b\nc\td\u0001")).isEqualTo("a\\\\b\\nc\\td\\u{1}");
    }

    /**
     * Builds a file with a secret key, a computed key that reads it and one that traps in a secret body.
     *
     * @param secret the secret value
     * @return the file text
     */
    @NotNull
    private static String secret(@NotNull final String secret) {
        return ALLOW + "[s]\nsecret pw: string = \"" + secret + "\"\n"
                + "secret len: int = ${ self.pw.len() }\n"
                + "secret trap: int = ${ self.pw.len() / 0 }\n";
    }
}
