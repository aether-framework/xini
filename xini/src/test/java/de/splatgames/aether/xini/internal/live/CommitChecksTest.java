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
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that every change of a configuration re-runs the checks it affects before it is published, and that a change
 * a check refuses leaves state, cells and listeners untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class CommitChecksTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A pool whose current size lies between its bounds, and a mode whose presence a check asks for by name.
     */
    private static final String POOL = ALLOW + "[pool]\nmin: int = 1\nmax: int = 10\ncurrent: int = 5\nmode = fast\n"
            + "check bounds = self.min <= self.current && self.current <= self.max\n"
            + "check moded = root.has(\"pool.mode\")\n";

    @Test
    @DisplayName("set refused by a check: XINI4010 with one XINI3022, nothing published, no event")
    void setIsRefused() {
        final XiniConfig config = load(POOL);
        final PublishedState before = state(config);
        final List<XiniChange> events = new ArrayList<>();
        config.onChange(events::add);

        final XiniCheckFailedException refused = assertThrows(XiniCheckFailedException.class,
                () -> config.set("pool.current", 20));
        final XiniEditResult result = config.trySet("pool.current", 20);

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4010"),
                () -> assertThat(refused.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI4010", "XINI3022"),
                () -> assertThat(refused.diagnostics().getFirst().message())
                        .isEqualTo("the change was rolled back: 1 check(s) fail"),
                () -> assertThat(refused.diagnostics().get(1).message())
                        .isEqualTo("check `pool.bounds` failed: the check is false"),
                () -> assertThat(refused.failedChecks()).containsExactly(XiniPath.parse("pool.bounds")),
                () -> assertThat(refused.path()).isEqualTo(XiniPath.parse("pool.current")),
                () -> assertThat(refused.reason()).as("the key is writable, the value refused")
                        .isEqualTo(XiniWritability.WRITABLE),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactly("XINI4010", "XINI3022"),
                () -> assertThat(result.failedChecks()).containsExactly(XiniPath.parse("pool.bounds")),
                () -> assertThat(result.changedPaths()).isEmpty(),
                () -> assertThat(state(config)).isSameAs(before),
                () -> assertThat(config.getInt("pool.current")).isEqualTo(5),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(events).isEmpty());
    }

    @Test
    @DisplayName("a change every check accepts is published, and its result lists no failed check")
    void acceptedChangeIsPublished() {
        final XiniConfig config = load(POOL);

        final XiniEditResult result = config.trySet("pool.current", 9);

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.failedChecks()).isEmpty(),
                () -> assertThat(result.changedPaths()).containsExactly(XiniPath.parse("pool.current")),
                () -> assertThat(config.getInt("pool.current")).isEqualTo(9));
    }

    @Test
    @DisplayName("remove of a key a check asks for by name is refused")
    void removeIsRefused() {
        final XiniConfig config = load(POOL);

        assertRefused(config, () -> config.remove("pool.mode"), "pool.moded");
        assertThat(config.getString("pool.mode")).isEqualTo("fast");
    }

    @Test
    @DisplayName("reset that would break a check is refused and the change stays")
    void resetIsRefused() {
        final XiniConfig config = load(POOL);
        config.edit(transaction -> {
            transaction.set("pool.max", 3);
            transaction.set("pool.current", 3);
        });

        assertRefused(config, () -> config.reset("pool.current"), "pool.bounds");
        assertThat(config.getInt("pool.current")).isEqualTo(3);
    }

    @Test
    @DisplayName("replaceScript that would break a check is refused")
    void replaceScriptIsRefused() {
        final XiniConfig config = load(ALLOW + "[pool]\nmax: int = 10\ncurrent: int = ${ 5 }\n"
                + "check bounds = self.current <= self.max\n");

        assertRefused(config, () -> config.replaceScript("pool.current", 50), "pool.bounds");
        assertThat(config.getInt("pool.current")).isEqualTo(5);
    }

    @Test
    @DisplayName("edit and tryEdit refused by a check apply none of their changes")
    void editIsRefused() {
        final XiniConfig config = load(POOL);

        final XiniCheckFailedException refused = assertThrows(XiniCheckFailedException.class,
                () -> config.edit(transaction -> {
                    transaction.set("pool.current", 7);
                    transaction.set("pool.max", 6);
                }));
        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set("pool.current", 7);
            transaction.set("pool.max", 6);
        });

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4010"),
                () -> assertThat(refused.failedChecks()).containsExactly(XiniPath.parse("pool.bounds")),
                () -> assertThat(refused.path()).isEqualTo(XiniPath.parse("pool.current")),
                () -> assertThat(result.codes()).containsExactly("XINI4010", "XINI3022"),
                () -> assertThat(result.failedChecks()).containsExactly(XiniPath.parse("pool.bounds")),
                () -> assertThat(config.getInt("pool.current")).isEqualTo(5),
                () -> assertThat(config.getInt("pool.max")).isEqualTo(10),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("discardChanges refused by a check keeps the pending changes")
    void discardIsRefused() {
        final XiniConfig config = load(ALLOW + "[pool]\nvolatile min: int = 1\nmax: int = 10\ncurrent: int = 5\n"
                + "check bounds = self.min <= self.current && self.current <= self.max\n");
        config.set("pool.current", 8);
        config.set("pool.min", 8);

        assertRefused(config, config::discardChanges, "pool.bounds");
        assertAll(
                () -> assertThat(config.unsavedChanges()).containsExactly(XiniPath.parse("pool.current")),
                () -> assertThat(config.getInt("pool.current")).isEqualTo(8),
                () -> assertThat(config.getInt("pool.min")).isEqualTo(8));
    }

    @Test
    @DisplayName("every affected check runs, and a check that traps refuses with its trap")
    void everyCheckRuns() {
        final XiniConfig config = load(ALLOW + "[pool]\nmax: int = 10\ncurrent: int = 5\n"
                + "check upper = self.current <= self.max\n"
                + "check small = self.current < 20\n"
                + "check divides = 10 / (50 - self.current) >= 0\n"
                + "check unrelated = true\n");

        final XiniCheckFailedException refused = assertThrows(XiniCheckFailedException.class,
                () -> config.set("pool.current", 50));

        assertAll(
                () -> assertThat(refused.failedChecks()).containsExactly(XiniPath.parse("pool.upper"),
                        XiniPath.parse("pool.small"), XiniPath.parse("pool.divides")),
                () -> assertThat(refused.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI4010", "XINI3022", "XINI3022", "XINI3002"),
                () -> assertThat(refused.diagnostics().getFirst().message())
                        .isEqualTo("the change was rolled back: 3 check(s) fail"),
                () -> assertThat(config.getInt("pool.current")).isEqualTo(5));
    }

    @Test
    @DisplayName("a refused change of a secret key never shows the value: two secrets give equal output")
    void secretsAreMasked() {
        final String first = refusal("secret ", 4711);
        final String second = refusal("secret ", 4242);
        final String open = refusal("", 4711);

        assertAll(
                () -> assertThat(first).contains("XINI4010").contains("XINI3022").contains("***")
                        .doesNotContain("4711"),
                () -> assertThat(second).doesNotContain("4242"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(open).as("positive control").contains("4711"));
    }

    /**
     * Asserts that an operation is refused by exactly one check and changes nothing.
     *
     * @param config the configuration
     * @param operation the operation
     * @param check path of the check that refuses it
     */
    private static void assertRefused(@NotNull final XiniConfig config, @NotNull final Executable operation,
                                      @NotNull final String check) {
        final PublishedState before = state(config);
        final XiniCheckFailedException refused = assertThrows(XiniCheckFailedException.class, operation);
        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4010"),
                () -> assertThat(refused.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI4010", "XINI3022"),
                () -> assertThat(refused.failedChecks()).containsExactly(XiniPath.parse(check)),
                () -> assertThat(state(config)).isSameAs(before));
    }

    /**
     * Renders every view of a refused change of {@code pool.current}.
     *
     * @param modifier modifier of {@code pool.current}, empty or {@code "secret "}
     * @param value the refused value
     * @return the renderings, messages and string forms of the exception and the result
     */
    @NotNull
    private static String refusal(@NotNull final String modifier, final int value) {
        final XiniConfig config = load(ALLOW + "[pool]\nmax: int = 10\n" + modifier + "current: int = 5\n"
                + "check bounds = self.current <= self.max\n");
        final XiniCheckFailedException refused = assertThrows(XiniCheckFailedException.class,
                () -> config.set("pool.current", value));
        final XiniEditResult result = config.trySet("pool.current", value);
        return refused.getMessage() + '\n' + refused + '\n' + refused.render() + '\n' + result.render() + '\n'
                + result + '\n' + refused.diagnostics().stream().map(XiniDiagnostic::render).toList();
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
     * Returns the published state of a configuration.
     *
     * @param config the configuration
     * @return its current state
     */
    @NotNull
    private static PublishedState state(@NotNull final XiniConfig config) {
        return ((LiveConfig) config).state();
    }
}
