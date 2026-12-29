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
package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.lifecycle.ConformanceTables;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeatureStage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the order and the texts of the feature checks against the fixed conformance table of release line 9.9.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class FeatureLinesTest {

    /**
     * Span every check reports at.
     */
    @NotNull
    private static final Span SPAN = Span.of(0, 8, 40);

    /**
     * Verifies that a granted-looking request of the right stage, line and version passes.
     */
    @Test
    @DisplayName("a matching request passes every check")
    void matchingRequestPasses() {
        assertThat(check(XiniFeatureStage.PREVIEW, "test.preview", "9.9", 1, 0)).isNull();
        assertThat(check(XiniFeatureStage.EXPERIMENTAL, "test.experimental", "9.9", 1, 1)).isNull();
    }

    /**
     * Verifies every help row of an other release line.
     */
    @Test
    @DisplayName("an other release line explains what changed since")
    void otherLineHelps() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.preview", "9.8", 1, 0))).containsExactly(
                "XINI0224", "this `#feature` line is for XINI 9.8; this is XINI 9.9",
                "`test.preview` is still preview in XINI 9.9; read its changes in the release notes of 9.9, then "
                        + "write `for 9.9`");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.preview", "9.8", 1, 0))).containsExactly(
                "XINI0224", "this `#feature` line is for XINI 9.8; this is XINI 9.9",
                "`test.preview` is preview in XINI 9.9; write `#feature preview test.preview for 9.9` after reading "
                        + "its changes");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.withdrawn", "9.8", 1, 0)))
                .containsExactly("XINI0224", "this `#feature` line is for XINI 9.8; this is XINI 9.9",
                        "`test.withdrawn` was withdrawn in XINI 9.9: the design did not hold");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.preview", "10.0", 1, 0))).containsExactly(
                "XINI0224", "this `#feature` line is for XINI 10.0; this is XINI 9.9",
                "this file was written for XINI 10.0; load it with a release of line 10.0");
    }

    /**
     * Verifies that a line naming a feature that has become stable or deprecated warns for the running and older lines.
     */
    @Test
    @DisplayName("a feature that has become stable warns for the running and every older release line")
    void stableFeatureWarnsOnOlderLines() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.stable", "9.8", 1, 0))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.stable", "0.1", 1, 0))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.stable", "9.8", 1, 1))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.deprecated", "9.8", 1, 1))).containsExactly(
                "XINI0227", "feature `test.deprecated` is deprecated since XINI 9.9 and needs no `#feature` line",
                "remove this line", "the successor is `test.stable`");
        assertThat(severity(check(XiniFeatureStage.PREVIEW, "test.stable", "9.8", 1, 0))).isEqualTo(Severity.WARNING);
        assertThat(severity(check(XiniFeatureStage.PREVIEW, "test.stable", "9.9", 1, 0))).isEqualTo(Severity.WARNING);
    }

    /**
     * Verifies that a removed feature that a file still sees as deprecated names the line of the deprecation.
     */
    @Test
    @DisplayName("an older line of a removed feature names the line of the deprecation")
    void removedSeenAsDeprecated() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.removed", "9.8", 1, 0))).containsExactly(
                "XINI0227", "feature `test.removed` is deprecated since XINI 9.8 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`");
    }

    /**
     * Verifies that the error stays where the meaning may have changed or the file needs a newer release.
     */
    @Test
    @DisplayName("an unfinished feature of an older line and any feature of a newer line stay errors")
    void unfinishedAndNewerLinesStayErrors() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.preview", "9.8", 1, 0)).getFirst())
                .isEqualTo("XINI0224");
        assertThat(severity(check(XiniFeatureStage.PREVIEW, "test.preview", "9.8", 1, 0))).isEqualTo(Severity.ERROR);
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.preview", "9.9", 1, 0)).getFirst())
                .isEqualTo("XINI0225");
        assertThat(severity(check(XiniFeatureStage.EXPERIMENTAL, "test.preview", "9.9", 1, 0)))
                .isEqualTo(Severity.ERROR);
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.removed", "9.8", 2, 0))).containsExactly(
                "XINI0224", "this `#feature` line is for XINI 9.8; this is XINI 9.9",
                "`test.removed` was removed in XINI 9.9: nothing needs it any more");
        assertThat(severity(check(XiniFeatureStage.PREVIEW, "test.removed", "9.8", 2, 0))).isEqualTo(Severity.ERROR);
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.withdrawn", "9.8", 1, 0)).getFirst())
                .isEqualTo("XINI0224");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.stable", "10.0", 1, 0))).containsExactly(
                "XINI0224", "this `#feature` line is for XINI 10.0; this is XINI 9.9",
                "this file was written for XINI 10.0; load it with a release of line 10.0");
        assertThat(severity(check(XiniFeatureStage.PREVIEW, "test.stable", "10.0", 1, 0))).isEqualTo(Severity.ERROR);
    }

    /**
     * Verifies the reports of the running release line in their fixed order.
     */
    @Test
    @DisplayName("the running release line reports retired, stable, unknown, stage and version in that order")
    void runningLineReports() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.withdrawn", "9.9", 1, 0))).containsExactly(
                "XINI0226", "feature `test.withdrawn` was withdrawn in XINI 9.9: the design did not hold",
                "the successor is `test.preview`");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.removed", "9.9", 2, 0))).containsExactly(
                "XINI0226", "feature `test.removed` was removed in XINI 9.9: nothing needs it any more");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.removed", "9.9", 1, 1))).containsExactly(
                "XINI0227", "feature `test.removed` is deprecated since XINI 9.8 and needs no `#feature` line",
                "remove this line");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.stable", "9.9", 1, 1))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.stable", "9.9", 1, 0))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.stable", "9.9", 1, 0))).containsExactly(
                "XINI0227", "feature `test.stable` is stable since XINI 9.9 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.deprecated", "9.9", 1, 1))).containsExactly(
                "XINI0227", "feature `test.deprecated` is deprecated since XINI 9.9 and needs no `#feature` line",
                "remove this line", "the successor is `test.stable`");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.deprecated", "9.9", 1, 0))).containsExactly(
                "XINI0227", "feature `test.deprecated` is deprecated since XINI 9.9 and needs no `#feature` line",
                "remove this line and declare `#xini 1.1`", "the successor is `test.stable`");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.preveiw", "9.9", 1, 0))).containsExactly(
                "XINI0223", "unknown feature `test.preveiw`", "did you mean `test.preview`?");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.preveiw", "9.8", 1, 0))).containsExactly(
                "XINI0223", "unknown feature `test.preveiw`", "did you mean `test.preview`?");
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "units.nautical", "9.9", 1, 0))).containsExactly(
                "XINI0223", "unknown feature `units.nautical`",
                "this release has no feature of that name");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.preview", "9.9", 1, 0))).containsExactly(
                "XINI0225", "`test.preview` is a preview feature in XINI 9.9, not experimental",
                "write `#feature preview test.preview for 9.9`");
        assertThat(describe(check(XiniFeatureStage.EXPERIMENTAL, "test.experimental", "9.9", 1, 0)))
                .containsExactly("XINI0008", "`test.experimental` needs language version 1.1; this file declares 1.0",
                        "raise the header to `#xini 1.1`");
    }

    /**
     * Verifies that the stage check comes before the version check.
     */
    @Test
    @DisplayName("a wrong stage wins over a low language version")
    void stageBeforeVersion() {
        assertThat(describe(check(XiniFeatureStage.PREVIEW, "test.experimental", "9.9", 1, 0)).getFirst())
                .isEqualTo("XINI0225");
    }

    /**
     * Runs the checker against the conformance table.
     *
     * @param written stage word
     * @param name feature name
     * @param line release line
     * @param major declared major language version
     * @param minor declared minor language version
     * @return the first failure, or {@code null}
     */
    @Nullable
    private static Diagnostic check(@NotNull final XiniFeatureStage written, @NotNull final String name,
                                    @NotNull final String line, final int major, final int minor) {
        return FeatureLines.check(ConformanceTables.conformance(), written, name, line, major, minor, SPAN);
    }

    /**
     * Returns the severity of a diagnostic that must be present.
     *
     * @param diagnostic the diagnostic
     * @return its severity
     */
    @NotNull
    private static Severity severity(@Nullable final Diagnostic diagnostic) {
        assertThat(diagnostic).isNotNull();
        return Objects.requireNonNull(diagnostic).severity();
    }

    /**
     * Describes a diagnostic as its code, its message and its notes.
     *
     * @param diagnostic the diagnostic
     * @return code, message and notes in order
     */
    @NotNull
    private static List<String> describe(@Nullable final Diagnostic diagnostic) {
        assertThat(diagnostic).isNotNull();
        final Diagnostic present = Objects.requireNonNull(diagnostic);
        assertThat(present.anchorSpan()).isEqualTo(SPAN);
        final ArrayList<String> result = new ArrayList<>();
        result.add(present.code().id());
        result.add(present.message().toPlainString());
        present.notes().forEach(note -> result.add(note.message().toPlainString()));
        return List.copyOf(result);
    }
}
