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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the budget the constants and checks of one load share: {@code max(10,000,000, maxSteps)} steps, of which each
 * check gets at most what is left.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class LoadBudgetTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Body of a check that costs four million steps.
     */
    private static final String FOUR_MILLION = "{ let mut i = 0; while i < 4000000 { i += 1; } true }";

    /**
     * Note of the check that finds the budget used up.
     */
    private static final String USED_UP = "the load budget of 10000000 steps for constants and checks is used up";

    @Test
    @DisplayName("three checks of four million steps: the third, in include order, runs out of the load budget")
    void thirdCheckRunsOut() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", ALLOW
                + "[base]\ncheck first = " + FOUR_MILLION + "\ncheck second = " + FOUR_MILLION + "\n"));
        final String root = "#xini 1\n#include 'base.xini'\n#scripts allow\n[app]\ncheck third = "
                + FOUR_MILLION + "\n";

        final XiniLoadResult result = loader(5_000_000L).files(files).tryLoad(XiniSource.text("root.xini", root));

        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3011"),
                () -> assertThat(diagnostic.message())
                        .isEqualTo("step limit of 2000000 exceeded while evaluating `app.third`"),
                () -> assertThat(diagnostic.file()).endsWith("root.xini"),
                () -> assertThat(diagnostic.render()).contains(USED_UP)));
    }

    @Test
    @DisplayName("the checks the spent budget kept from running are named in a note")
    void unrunChecksAreNamed() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", ALLOW
                + "[base]\ncheck first = " + FOUR_MILLION + "\ncheck second = " + FOUR_MILLION + "\n"));
        final String root = "#xini 1\n#include 'base.xini'\n#scripts allow\n[app]\ncheck third = "
                + FOUR_MILLION + "\ncheck fourth = 1 == 1\ncheck fifth = 1 == 1\n";

        final XiniLoadResult result = loader(5_000_000L).files(files).tryLoad(XiniSource.text("root.xini", root));

        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.render()).contains(USED_UP),
                () -> assertThat(diagnostic.render())
                        .contains("not run, the budget is spent: app.fourth, app.fifth")));
    }

    @Test
    @DisplayName("a step limit above ten million is the load budget")
    void largerLimitIsTheBudget() {
        final XiniLoadResult result = loader(13_000_000L).tryLoad(XiniSource.text("app.xini", ALLOW
                + "[s]\ncheck a = " + FOUR_MILLION + "\ncheck b = " + FOUR_MILLION + "\ncheck c = " + FOUR_MILLION
                + "\n"));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    @DisplayName("the constants draw from the same budget as the checks")
    void constantsShareTheBudget() {
        final XiniLoadResult result = loader(5_000_000L).tryLoad(XiniSource.text("app.xini", ALLOW
                + "script {\n  const A: int = { let mut i = 0; while i < 4000000 { i += 1; } i };\n}\n"
                + "[s]\nv: int = ${ A }\ncheck a = " + FOUR_MILLION + "\ncheck b = " + FOUR_MILLION + "\n"));

        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3011"),
                () -> assertThat(diagnostic.message())
                        .isEqualTo("step limit of 2000000 exceeded while evaluating `s.b`"),
                () -> assertThat(diagnostic.render()).contains(USED_UP)));
    }

    @Test
    @DisplayName("a check that exceeds its own step limit gets no note about the load budget")
    void ownLimitHasNoBudgetNote() {
        final XiniLoadResult result = loader(1_000L).tryLoad(XiniSource.text("app.xini", ALLOW
                + "[s]\ncheck a = { let mut i = 0; while i < 2000 { i += 1; } true }\n"));

        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3011"),
                () -> assertThat(diagnostic.message())
                        .isEqualTo("step limit of 1000 exceeded while evaluating `s.a`"),
                () -> assertThat(diagnostic.render()).doesNotContain("load budget")));
    }

    /**
     * Returns a loader that grants scripts and runs each under a step limit.
     *
     * @param maxSteps the step limit of one evaluation
     * @return the loader
     */
    @NotNull
    private static XiniLoader.Builder loader(final long maxSteps) {
        return Xini.loader().scripts(ScriptMode.ALLOW)
                .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults().withMaxSteps(maxSteps)));
    }
}
