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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that editor diagnostics include the script checks of files that request scripts, and that no script runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ScriptAnalysisTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/scripts.xini";

    /**
     * A computed value with an operator its operand type does not define.
     */
    private static final String MIXED = "k = ${ 1 + \"a\" }\n";

    @Test
    @DisplayName("a file that requests scripts gets the script operator error at its span")
    void requestedScriptIsChecked() {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, "#xini 1\n#scripts allow\n" + MIXED)) {
            final List<FileDiagnostic> diagnostics = diagnostics(fixture);
            assertThat(diagnostics).extracting(ScriptAnalysisTest::code).containsExactly("XINI2307");
            assertThat(diagnostics.getFirst().file()).isEqualTo(fixture.file());
            assertThat(diagnostics.getFirst().range()).isEqualTo(TextRange.of(30, 37));
        }
    }

    @Test
    @DisplayName("a file that does not request scripts gets no script diagnostic")
    void silentFileIsNotChecked() {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, "#xini 1\n" + MIXED)) {
            assertThat(diagnostics(fixture)).extracting(ScriptAnalysisTest::code).doesNotContain("XINI2307");
        }
    }

    @Test
    @DisplayName("an endless loop and a division by zero are checked and never executed")
    void scriptsAreNeverExecuted() {
        final String text = "#xini 1\n#scripts allow\nn: int = ${ loop {} }\nd: int = ${ 1 / 0 }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            assertThat(diagnostics(fixture)).extracting(ScriptAnalysisTest::code)
                    .noneMatch(code -> code.startsWith("XINI3"));
        }
    }

    @Test
    @DisplayName("host functions and write grants that only the host knows are not reported")
    void hostGrantsAreNotReported() {
        final String text = "#xini 1\n#scripts allow\nscript { extern fn f(x: int) -> int; }\n"
                + "r: int = ${ host::f(1) }\n[a]\nb = 0\nmut fn w() { self.b = 1; }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            assertThat(diagnostics(fixture)).extracting(ScriptAnalysisTest::code)
                    .doesNotContain("XINI2610", "XINI2611", "XINI2612", "XINI2613");
        }
    }

    @Test
    @DisplayName("the follow-up of a hidden unbound host function is hidden with its cause")
    void unboundHostFunctionHasNoFollowUp() {
        final String text = "#xini 1\n#scripts allow\nscript { extern fn f(x: int) -> int; }\n"
                + "r: int = ${ host::f(1) }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            assertThat(diagnostics(fixture)).extracting(ScriptAnalysisTest::code)
                    .doesNotContain("XINI2611", "XINI2201");
        }
    }

    @Test
    @DisplayName("diagnostics that both the model check and the script check reach are published once")
    void sharedDiagnosticsArePublishedOnce() {
        final String text = "#xini 1\n#scripts allow\nbad = \"open\n" + MIXED;
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            final List<FileDiagnostic> diagnostics = diagnostics(fixture);
            assertThat(diagnostics).extracting(ScriptAnalysisTest::code).contains("XINI1000");
            assertThat(new HashSet<>(diagnostics)).hasSameSizeAs(diagnostics);
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI1000")).hasSize(1);
        }
    }

    /**
     * Returns the current diagnostics of the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @return the host's mapped diagnostics
     */
    @NotNull
    private static List<FileDiagnostic> diagnostics(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE);
    }

    /**
     * Returns the code identifier of a mapped diagnostic.
     *
     * @param item mapped diagnostic
     * @return code identifier, or an empty string for an uncoded diagnostic
     */
    @NotNull
    private static String code(@NotNull final FileDiagnostic item) {
        return item.diagnostic().code() == null ? "" : Objects.requireNonNull(item.diagnostic().code()).id();
    }
}
