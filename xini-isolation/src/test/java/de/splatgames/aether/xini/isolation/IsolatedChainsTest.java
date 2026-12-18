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
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated reads and live edits equal the in-process ones when computed keys read computed keys: after every step the
 * isolated read gives the value the in-process read gives, and a change that breaks a check in process is refused
 * under isolation, in both modes of the first evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class IsolatedChainsTest {

    /**
     * Header of the scripted files.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * The first computed keys of a chain over {@code s.x}.
     */
    private static final String CHAIN = "[s]\nx: int = 1\ny: int = ${ self.x + 1 }\nz: int = ${ self.y + 1 }\n"
            + "w: int = ${ self.z + 1 }\n";

    /**
     * One case: files and the steps run against them, each {@code get PATH}, {@code set PATH INT} or
     * {@code sets PATH TEXT}.
     *
     * @param name the name shown
     * @param files the files, the root is {@code input.xini}
     * @param steps the steps
     * @param expected a text that the in-process transcript must contain, so that the case proves something
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Scenario(@NotNull String name, @NotNull Map<String, String> files, @NotNull List<String> steps,
                    @NotNull String expected) {

        /**
         * Names the case.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * The cases, each in both modes.
     *
     * @return the arguments: a case and whether every key is evaluated after the load
     */
    @NotNull
    static Stream<Arguments> cases() {
        final List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(one("check over three computed keys", HEAD + CHAIN + "check ok = self.w < 10\n",
                List.of("get s.w", "set s.x 100", "get s.w", "set s.x 5", "get s.w", "set s.x 20", "get s.z"),
                "set s.x 100 -> XiniCheckFailedException[s.ok]"));
        scenarios.add(one("stale value over three computed keys", HEAD + CHAIN,
                List.of("get s.w", "set s.x 10", "get s.w", "set s.x 20", "get s.w", "get s.y"), "get s.w -> 13"));
        scenarios.add(one("answers kept ahead", HEAD + CHAIN,
                List.of("get s.w", "get s.z", "set s.x 10", "get s.z", "get s.y"), "get s.z -> 12"));
        scenarios.add(one("answers kept ahead at depth two", HEAD + CHAIN + "q: int = 3\np: int = ${ self.q }\n",
                List.of("get s.p", "get s.z", "set s.x 10", "get s.z", "get s.w"), "get s.z -> 12"));
        final StringBuilder five = new StringBuilder(HEAD + "[s]\nx: int = 1\n");
        for (int index = 1; index <= 5; index++) {
            five.append('k').append(index).append(": int = ${ self.").append(index == 1 ? "x" : "k" + (index - 1))
                    .append(" + 1 }\n");
        }
        scenarios.add(one("chain of five", five + "check ok = self.k5 < 100\n",
                List.of("get s.k5", "get s.k3", "set s.x 50", "get s.k5", "set s.x 99", "get s.k5", "get s.k2"),
                "set s.x 99 -> XiniCheckFailedException[s.ok]"));
        scenarios.add(new Scenario("chain through another file", Map.of(
                "input.xini", HEAD + "#include 'base.xini'\n[s]\nz: int = ${ self.y + 1 }\n"
                        + "w: int = ${ self.z + 1 }\ncheck ok = self.w < 10\n",
                "base.xini", HEAD + "[s]\nx: int = 1\ny: int = ${ self.x + 1 }\n"),
                List.of("get s.w", "set s.x 100", "get s.w", "set s.x 4", "get s.w", "get s.y"),
                "set s.x 100 -> XiniCheckFailedException[s.ok]"));
        scenarios.add(one("diamond", HEAD + "[s]\na: int = 1\nb: int = ${ self.a + 1 }\nc: int = ${ self.a + 2 }\n"
                        + "d: int = ${ self.b + self.c }\ne: int = ${ self.d + 1 }\ncheck ok = self.e < 100\n",
                List.of("get s.e", "get s.d", "set s.a 20", "get s.e", "set s.a 60", "get s.d", "get s.b"),
                "set s.a 60 -> XiniCheckFailedException[s.ok]"));
        scenarios.add(one("dynamic read by a value", HEAD + CHAIN + "name: string = \"w\"\n"
                        + "dr: long = ${ match root.get(\"s.\" + self.name) { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "check ok = self.dr < 50\n",
                List.of("get s.dr", "set s.x 10", "get s.dr", "sets s.name z", "get s.dr", "set s.x 100",
                        "set s.x 70", "get s.dr", "get s.w"),
                "get s.dr -> 4"));
        scenarios.add(one("cycle next to a chain", HEAD + CHAIN
                        + "cx: long = ${ match root.get(\"s.cy\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "cy: long = ${ match root.get(\"s.cx\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "check ok = self.w < 10\n",
                List.of("get s.cx", "get s.w", "set s.x 10", "get s.cy", "get s.w", "set s.x 3", "get s.w"),
                "get s.cx -> script XINI"));
        scenarios.add(one("secret chain", HEAD + "[s]\nsecret x: int = 1\nsecret y: int = ${ self.x + 1 }\n"
                        + "secret z: int = ${ self.y + 1 }\ncheck ok = self.z < 10000\n",
                List.of("set s.x 77777", "get s.z", "set s.x 5", "get s.z"),
                "set s.x 77777 -> XiniCheckFailedException[s.ok]"));
        final StringBuilder many = new StringBuilder(HEAD + "[s]\nx: int = 1\n");
        for (int index = 1; index <= 40; index++) {
            many.append('k').append(index).append(": int = ${ self.").append(index == 1 ? "x" : "k" + (index - 1))
                    .append(" + 1 }\n");
        }
        scenarios.add(one("chain of forty", many + "check ok = self.k40 < 100\n",
                List.of("get s.k40", "get s.k20", "set s.x 70", "get s.k40", "set s.x 5", "get s.k40", "get s.k20"),
                "set s.x 70 -> XiniCheckFailedException[s.ok]"));
        return scenarios.stream().flatMap(scenario -> Stream.of(true, false)
                .map(all -> Arguments.of(scenario, all)));
    }

    /**
     * The steps give the same transcript in a worker as in process.
     *
     * @param scenario the case
     * @param all whether the worker evaluates every key after the first request
     */
    @ParameterizedTest(name = "{0}, evaluateAllAfterLoad={1}")
    @MethodSource("cases")
    void isolatedEqualsInProcess(@NotNull final Scenario scenario, final boolean all) {
        final List<String> inProcess = transcript(scenario, null);
        assertThat(String.join("\n", inProcess)).contains(scenario.expected());
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkers(1)).evaluateAllAfterLoad(all).build()) {
            assertThat(transcript(scenario, isolation)).isEqualTo(inProcess);
        }
    }

    /**
     * With every key evaluated after the load, a computed key of a file whose scripts do not run does not spoil the
     * round: the other keys are answered from what the round kept, with no worker left.
     */
    @Test
    void keyOfAFileWithoutScriptsDoesNotSpoilTheRound() {
        final Map<String, String> files = Map.of(
                "input.xini", HEAD + "#include 'low.xini'\n[a]\n"
                        + "v: long = ${ match root.get(\"computed\") { Some(Value::Int(v)) => v, _ => 0L } }\n"
                        + "other: int = ${ 7 }\nthird: int = ${ self.other + 1 }\n",
                "low.xini", "#xini 1\n#module low\n#scripts text\ncomputed: int = ${ 1 }\n");
        final XiniIsolation isolation = XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkers(1)).evaluateAllAfterLoad(true).build();
        try {
            final XiniConfig config = load(files, isolation);
            assertThat(failure(config, "a.v")).startsWith("script XINI3019");
            isolation.close();
            assertThat(config.getInt("a.other")).isEqualTo(7);
            assertThat(config.getInt("a.third")).isEqualTo(8);
        } finally {
            isolation.close();
        }
    }

    /**
     * Runs the steps of a case and records what each step gave.
     *
     * @param scenario the case
     * @param isolation the isolation, or {@code null} for the in-process executor
     * @return one line per step
     */
    @NotNull
    private static List<String> transcript(@NotNull final Scenario scenario, @Nullable final XiniIsolation isolation) {
        final XiniConfig config = load(scenario.files(), isolation);
        final List<String> lines = new ArrayList<>();
        for (final String step : scenario.steps()) {
            final String[] part = step.split(" ");
            String result;
            try {
                result = switch (part[0]) {
                    case "get" -> String.valueOf(config.getInt(part[1]));
                    case "set" -> {
                        config.set(part[1], Integer.parseInt(part[2]));
                        yield "ok";
                    }
                    default -> {
                        config.set(part[1], part[2]);
                        yield "ok";
                    }
                };
            } catch (final XiniCheckFailedException refused) {
                result = "XiniCheckFailedException" + refused.failedChecks();
                assertThat(refused.getMessage()).doesNotContain("77777");
            } catch (final XiniScriptFailedException failed) {
                result = "script " + failed.failure().code().id();
                assertThat(failed.getMessage()).doesNotContain("77777");
            }
            lines.add(step + " -> " + result);
        }
        return lines;
    }

    /**
     * Returns the description of the failure of a read that must fail.
     *
     * @param config the configuration
     * @param path the key
     * @return {@code script} and the code
     */
    @NotNull
    private static String failure(@NotNull final XiniConfig config, @NotNull final String path) {
        try {
            config.getLong(path);
        } catch (final XiniScriptFailedException failed) {
            return "script " + failed.failure().code().id();
        }
        return "no failure";
    }

    /**
     * Loads the files with scripts allowed and the isolation, or in process.
     *
     * @param files the files, the root is {@code input.xini}
     * @param isolation the isolation, or {@code null} for in process
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final Map<String, String> files, @Nullable final XiniIsolation isolation) {
        final ScriptExecutorFactory factory = isolation == null ? ScriptExecutorFactory.inProcess() : isolation;
        return Xini.loader().scripts(ScriptPolicy.allow().build()).executor(factory).build()
                .load(XiniSource.memory(XiniMemoryFiles.of(files), "input.xini"));
    }

    /**
     * Builds a case with one file.
     *
     * @param name the name
     * @param text the root text
     * @param steps the steps
     * @param expected a text of the in-process transcript
     * @return the case
     */
    @NotNull
    private static Scenario one(@NotNull final String name, @NotNull final String text,
                                @NotNull final List<String> steps, @NotNull final String expected) {
        return new Scenario(name, Map.of("input.xini", text), steps, expected);
    }
}
