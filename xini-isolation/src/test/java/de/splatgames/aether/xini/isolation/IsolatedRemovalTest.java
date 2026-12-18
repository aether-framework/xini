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
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Computed keys read after a key was removed have the same values in a worker as in process.
 *
 * <p>Every isolation is closed in the test that opened it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class IsolatedRemovalTest {

    /**
     * Settings with one worker.
     */
    private static final IsolationSettings ONE = IsolationSettings.defaults().withWorkers(1);

    /**
     * Header of a file whose scripts run.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A script reads a removed key as absent, and a key that does not depend on it is evaluated as before.
     */
    @Test
    void removedKeyIsAbsent() {
        final Map<String, String> files = Map.of("app.xini", ALLOW + "p: int = 3\na: int = 1\n"
                + "b: int = ${ self.a + 1 }\n" + dynamic("seen", "p"));

        assertReads(files, config -> config.remove("p"), List.of("b=2", "seen=-1"), "b", "seen");
    }

    /**
     * A removed key that overrode a key of an included file is read in the worker as in process, by a script of
     * either file.
     */
    @Test
    void removedOverrideOfAnIncludedKey() {
        final Map<String, String> files = Map.of(
                "app.xini", ALLOW + "#include 'part.xini'\noverride a: int = 5\n" + dynamic("outer", "a"),
                "part.xini", ALLOW + "a: int = 1\n" + dynamic("inner", "a"));

        assertReads(files, config -> { }, List.of("outer=5", "inner=5"), "outer", "inner");
        assertReads(files, config -> config.remove("a"), List.of("outer=-1", "inner=-1"), "outer", "inner");
    }

    /**
     * A section all of whose keys were removed is gone for a script that asks for it.
     */
    @Test
    void removedSection() {
        final Map<String, String> files = Map.of("app.xini", ALLOW + "there: boolean = ${ root.has(\"s\") }\n"
                + "n: int = ${ 2 }\n[s]\nx: int = 1\ny: int = ${ 7 }\n[s.t]\nz: int = 3\n");

        assertReads(files, config -> {
            config.remove("s.x");
            config.remove("s.y");
            config.remove("s.t.z");
        }, List.of("there=false", "n=2"), "there", "n");
    }

    /**
     * A key that was removed and then set again has the new value.
     */
    @Test
    void removedAndSetAgain() {
        final Map<String, String> files = Map.of("app.xini", ALLOW + "p: int = 3\nq: int = 4\n"
                + dynamic("first", "p") + dynamic("second", "q"));

        assertReads(files, config -> {
            config.remove("p");
            config.remove("q");
            config.set("p", 8);
        }, List.of("first=8", "second=-1"), "first", "second");
    }

    /**
     * A removed key that comes back by a reset has its value of the file again.
     */
    @Test
    void removedAndReset() {
        final Map<String, String> files = Map.of("app.xini", ALLOW + "p: int = 3\n" + dynamic("seen", "p"));

        assertReads(files, config -> {
            config.remove("p");
            assertThat(config.getInt("seen")).isEqualTo(-1);
            config.reset("p");
        }, List.of("seen=3"), "seen");
    }

    /**
     * A removed computed key is absent as well, and a check that holds only with the other change of the same edit
     * does not stop the worker.
     */
    @Test
    void removedComputedKeyAndChecks() {
        final Map<String, String> files = Map.of("app.xini", ALLOW + "p: int = ${ 3 }\nq: int = 0\n"
                + dynamic("seen", "p") + dynamic("other", "q")
                + "check one = self.seen + self.other > 0L\n");

        assertReads(files, config -> config.edit(edit -> {
            edit.set("q", 9);
            edit.remove("p");
        }), List.of("seen=-1", "other=9"), "seen", "other");
    }

    /**
     * Returns the line of a computed key that reads another by name and is {@code -1} when there is none.
     *
     * @param key the computed key
     * @param read the key it reads
     * @return the line
     */
    @NotNull
    private static String dynamic(@NotNull final String key, @NotNull final String read) {
        return key + ": long = ${ match root.get(\"" + read + "\") { Some(Value::Int(v)) => v, _ => -1L } }\n";
    }

    /**
     * Changes a configuration in process and one whose scripts run in a worker, and checks the reads of both.
     *
     * @param files the files, the root is {@code app.xini}
     * @param change the live change
     * @param expected the expected reads as {@code key=value}
     * @param keys the keys to read
     */
    private static void assertReads(@NotNull final Map<String, String> files,
                                    @NotNull final Consumer<XiniConfig> change, @NotNull final List<String> expected,
                                    @NotNull final String... keys) {
        assertThat(reads(ScriptExecutorFactory.inProcess(), files, change, keys)).as("in process")
                .isEqualTo(expected);
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            assertThat(reads(isolation, files, change, keys)).as("in a worker").isEqualTo(expected);
        }
    }

    /**
     * Loads the files, changes the configuration and reads keys.
     *
     * @param factory the factory of the executor
     * @param files the files
     * @param change the live change
     * @param keys the keys to read
     * @return each key with its value, or with the code of its failure
     */
    @NotNull
    private static List<String> reads(@NotNull final ScriptExecutorFactory factory,
                                      @NotNull final Map<String, String> files,
                                      @NotNull final Consumer<XiniConfig> change, @NotNull final String... keys) {
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).executor(factory)
                .load(XiniSource.memory(XiniMemoryFiles.of(files), "app.xini"));
        change.accept(config);
        final List<String> read = new ArrayList<>();
        for (final String key : keys) {
            try {
                read.add(key + "=" + config.getString(key));
            } catch (final XiniScriptFailedException failure) {
                read.add(key + "=" + failure.failure().code().id());
            }
        }
        return read;
    }
}
