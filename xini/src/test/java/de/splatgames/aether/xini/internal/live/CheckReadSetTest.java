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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.EvaluationLog;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests which checks a change re-runs: those whose recorded read set meets the changed paths or the cells that read
 * them, the volatile ones always, and none at all in a load whose scripts do not run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class CheckReadSetTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A check that reads a computed key, which reads a plain one, beside a key no script reads.
     */
    private static final String CHAIN = ALLOW + "[s]\nk: int = 1\nc: int = ${ self.k * 2 }\nother: int = 0\n"
            + "check cc = self.c < 100\n";

    @Test
    @DisplayName("a change that no read set touches runs no check and evaluates nothing")
    void untouchedChangeRunsNothing() {
        final XiniConfig config = load(CHAIN);
        final EvaluationLog log = log(config);
        final long total = log.total();
        final long hits = log.hits(XiniPath.parse("s.c"));

        config.set("s.other", 5);

        assertAll(
                () -> assertThat(log.total()).isEqualTo(total),
                () -> assertThat(log.hits(XiniPath.parse("s.c"))).as("the check did not run").isEqualTo(hits),
                () -> assertThat(config.getInt("s.other")).isEqualTo(5));
    }

    @Test
    @DisplayName("a change of a key a cell reads re-runs the check that reads the cell, and its cells are published")
    void transitiveReadRunsTheCheck() {
        final XiniConfig config = load(CHAIN);
        final XiniPath cell = XiniPath.parse("s.c");

        config.set("s.k", 2);
        final long evaluated = log(config).evaluations(cell);
        final int value = config.getInt("s.c");

        assertAll(
                () -> assertThat(evaluated).as("the check evaluated the cell again").isEqualTo(2L),
                () -> assertThat(value).isEqualTo(4),
                () -> assertThat(log(config).evaluations(cell)).as("the read answers from the published cell")
                        .isEqualTo(2L),
                () -> assertThat(checkFails(config, "s.k", 60)).containsExactly(XiniPath.parse("s.cc")));
    }

    @Test
    @DisplayName("a refused change leaves the cells of the published state untouched")
    void refusalKeepsTheOldCells() {
        final XiniConfig config = load(CHAIN);
        final XiniPath cell = XiniPath.parse("s.c");

        assertThrows(XiniCheckFailedException.class, () -> config.set("s.k", 60));
        final long evaluated = log(config).evaluations(cell);
        final long hits = log(config).hits(cell);
        final int value = config.getInt("s.c");

        assertAll(
                () -> assertThat(value).isEqualTo(2),
                () -> assertThat(log(config).evaluations(cell)).isEqualTo(evaluated),
                () -> assertThat(log(config).hits(cell)).isEqualTo(hits + 1L));
    }

    @Test
    @DisplayName("a key a check read at load through a dynamic get counts")
    void dynamicReadCounts() {
        final XiniConfig config = load(ALLOW + "[s]\nx: int = 1\n"
                + "check d = match root.get(\"s.x\") { Some(Value::Int(v)) => v < 10, _ => true }\n");

        assertThat(checkFails(config, "s.x", 20)).containsExactly(XiniPath.parse("s.d"));
        assertThat(config.getInt("s.x")).isEqualTo(1);
    }

    @Test
    @DisplayName("a section whose membership changes counts for a check that lists it")
    void membershipCounts() {
        final XiniConfig config = load(ALLOW + "[t]\na = 1\nb = 2\n[s]\ncheck few = root.t.keys().len() < 3\n");

        assertThat(checkFails(config, "t.c", 3)).containsExactly(XiniPath.parse("s.few"));
        assertThat(config.has("t.c")).isFalse();
    }

    @Test
    @DisplayName("a volatile check runs at every change")
    void volatileCheckAlwaysRuns() {
        final AtomicBoolean flag = new AtomicBoolean(true);
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("flag", FunctionResultType.of(XiniType.BOOLEAN)),
                        _ -> HostResult.of(XiniValue.of(flag.get())))
                .build();
        final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.text("app.xini", ALLOW
                + "script {\n  @volatile extern fn flag() -> boolean;\n}\n[s]\nother: int = 0\n"
                + "check v = host::flag()\n"));

        config.set("s.other", 1);
        flag.set(false);

        assertThat(checkFails(config, "s.other", 2)).containsExactly(XiniPath.parse("s.v"));
        assertThat(config.getInt("s.other")).isEqualTo(1);
    }

    @Test
    @DisplayName("denied and text files and INI loads run no check and ask no more queries than a file without one")
    void noScriptsRunNoCheck() {
        final String denied = "#xini 1\n#scripts deny\n[s]\nk: int = 1\n";
        final String text = ALLOW + "[s]\nk: int = 1\n";
        final String check = "check never = false\n";

        assertAll(
                () -> assertThat(setCost(ScriptMode.ALLOW, "app.xini", denied + check))
                        .isEqualTo(setCost(ScriptMode.ALLOW, "app.xini", denied)),
                () -> assertThat(setCost(ScriptMode.TEXT, "app.xini", text + check))
                        .isEqualTo(setCost(ScriptMode.TEXT, "app.xini", text)),
                () -> assertThat(setCost(ScriptMode.ALLOW, "app.ini", "[s]\nk = 1\n")).isNotNegative());
    }

    /**
     * Sets a key of a file whose scripts do not run and returns the queries the change executed.
     *
     * @param mode script mode of the loader
     * @param name name of the file
     * @param file the file, with a key {@code s.k}
     * @return the query executions of the change
     */
    private static long setCost(@NotNull final ScriptMode mode, @NotNull final String name,
                                @NotNull final String file) {
        final XiniConfig config = Xini.loader().scripts(mode).load(XiniSource.text(name, file));
        final PublishedState before = ((LiveConfig) config).state();
        final long executions = before.evaluator().statistics().executions();
        final XiniEditResult result = config.trySet("s.k", 2);
        assertThat(result.hasErrors()).isFalse();
        assertThat(config.getInt("s.k")).isEqualTo(2);
        assertThat(((LiveConfig) config).state().scripts().runsScripts()).isFalse();
        return before.evaluator().statistics().executions() - executions;
    }

    /**
     * Sets a key to a value a check refuses and returns the checks that refused it.
     *
     * @param config the configuration
     * @param path the key
     * @param value the value
     * @return the failed checks of the refusal
     */
    @NotNull
    private static List<XiniPath> checkFails(@NotNull final XiniConfig config, @NotNull final String path,
                                             final int value) {
        return assertThrows(XiniCheckFailedException.class, () -> config.set(path, value)).failedChecks();
    }

    /**
     * Loads a file whose scripts run.
     *
     * @param text the file
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text));
    }

    /**
     * Returns the evaluation log of a configuration.
     *
     * @param config the configuration
     * @return the log every state of the configuration shares
     */
    @NotNull
    private static EvaluationLog log(@NotNull final XiniConfig config) {
        final PublishedState state = ((LiveConfig) config).state();
        return state.scripts().log();
    }
}
