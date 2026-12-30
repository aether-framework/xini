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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic language-level detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LevelDetectionTest {

    @Test
    @DisplayName("forced level wins while preserving a valid marker")
    void forcedLevelWins() {
        final SourceText text = SourceText.of("a.ini", "#xini 1\n");
        final LevelDetection detection = XiniLanguage.detectLevel(text, XiniLevel.INI, "a.xini");
        final SourceUnit unit = SourceUnit.standalone(text);

        assertThat(detection.level()).isEqualTo(XiniLevel.INI);
        assertThat(detection.reason()).isEqualTo(LevelDetection.Reason.FORCED);
        assertThat(detection.marker()).isEqualTo(LevelDetection.MarkerState.VALID);
        assertThat(detection.markerMajor()).isEqualTo(1);
        assertThat(detection.markerMinor()).isZero();
        assertThat(detection.markerStart()).isZero();
        assertThat(detection.markerEnd()).isEqualTo(7);
        assertThat(detection.diagnostics(unit.id())).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.code().id()).isEqualTo("XINI0007"));
    }

    @Test
    @DisplayName("marker beats extension and classifies newer and malformed versions")
    void markerBeatsExtension() {
        final LevelDetection newer = XiniLanguage.detectLevel(SourceText.of("a.ini", "#xini 1.4\n"), null, "a.ini");
        final LevelDetection malformed = XiniLanguage.detectLevel(SourceText.of("a.ini", "#xini one\n"), null, "a.ini");

        assertThat(newer.level()).isEqualTo(XiniLevel.XINI);
        assertThat(newer.reason()).isEqualTo(LevelDetection.Reason.MARKER);
        assertThat(newer.marker()).isEqualTo(LevelDetection.MarkerState.UNSUPPORTED);
        assertThat(malformed.marker()).isEqualTo(LevelDetection.MarkerState.MALFORMED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '%', value = {
            "#xini | `#xini` needs a version, such as `#xini 1` or `#xini 1.1`",
            "%#xini \t % | `#xini` needs a version, such as `#xini 1` or `#xini 1.1`",
            "#xini one | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini v1 | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 1,1 | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 1. | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 01 | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 0 | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini(1) | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 99999999999999999999 | this is not a version of XINI; write `#xini 1` or `#xini 1.1`",
            "#xini 1.0 extra | nothing may follow the version here, not even a comment",
            "#xini 1 ; c | nothing may follow the version here, not even a comment",
            "#xini 1.1;c | nothing may follow the version here, not even a comment",
            "#xini 1 # c | nothing may follow the version here, not even a comment"})
    @DisplayName("a malformed marker is told apart by what is wrong with it")
    void malformedMarkers(@NotNull final String line, @NotNull final String message) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("a.xini", line + "\n"));

        assertThat(XiniLanguage.detectLevel(unit.text(), null, "a.xini").diagnostics(unit.id())).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString()).isEqualTo(message));
    }

    /**
     * Verifies that a malformed marker does not turn a file without the {@code .xini} extension into a XINI file.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "#xini rocks | settings.ini", "#xini | settings.ini", "#xini(x) | settings.ini",
            "#xini v1 | settings.ini", "#xini rocks | settings", "#xini rocks | settings.conf"})
    @DisplayName("a malformed marker in a file without .xini leaves it at INI level with a warning")
    void malformedMarkerKeepsIniLevel(@NotNull final String line, @NotNull final String name) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(name, line + "\n[a]\nk=v\n"));

        final LevelDetection detection = XiniLanguage.detectLevel(unit.text(), null, name);

        assertThat(detection.level()).isEqualTo(XiniLevel.INI);
        assertThat(detection.marker()).isEqualTo(LevelDetection.MarkerState.MALFORMED);
        assertThat(detection.diagnostics(unit.id())).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0004");
            assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING);
            assertThat(diagnostic.message().toPlainString()).startsWith("this `#xini` line is read as a comment: ");
        });
    }

    /**
     * Verifies that a marker that gives a version selects XINI level whatever the file is named, so that a mistake in
     * it is an error.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "#xini 1 ; c | settings.ini", "#xini 1.0.0 | settings.ini", "#xini 01 | settings",
            "#xini 1. | settings.conf"})
    @DisplayName("a malformed marker that gives a version selects XINI level and is an error")
    void brokenVersionIsAnError(@NotNull final String line, @NotNull final String name) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(name, line + "\n[a]\nk=v\n"));

        final LevelDetection detection = XiniLanguage.detectLevel(unit.text(), null, name);

        assertThat(detection.level()).isEqualTo(XiniLevel.XINI);
        assertThat(detection.diagnostics(unit.id())).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.code().id()).isEqualTo("XINI0002"));
    }

    @Test
    @DisplayName("extensions use ASCII folding only")
    void extensionsUseAsciiOnly() {
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.XINI").level())
                .isEqualTo(XiniLevel.XINI);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.xını").reason())
                .isEqualTo(LevelDetection.Reason.DEFAULT);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.XİNİ").reason())
                .isEqualTo(LevelDetection.Reason.DEFAULT);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, null).level())
                .isEqualTo(XiniLevel.INI);
    }

    @Test
    @DisplayName("level diagnostics select codes, arguments and marker spans")
    void reportsMarkerDiagnostics() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("a.ini", "#xini 2\n"));
        final LevelDetection unsupported = XiniLanguage.detectLevel(unit.text(), null, "a.ini");
        final LevelDetection malformed = XiniLanguage.detectLevel(
                SourceText.of("a.xini", "#xini one\n"), null, "a.xini");
        final LevelDetection trailingComment = XiniLanguage.detectLevel(
                SourceText.of("a.xini", "#xini 1 ; comment\n"), null, "a.xini");

        assertThat(unsupported.diagnostics(unit.id())).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0001");
            assertThat(diagnostic.anchorSpan().start()).isZero();
            assertThat(diagnostic.anchorSpan().end()).isEqualTo(7);
            assertThat(diagnostic.message().toPlainString())
                    .isEqualTo("unsupported XINI version `2`; this library supports up to `1.1`");
        });
        assertThat(malformed.diagnostics(unit.id())).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0002");
            assertThat(diagnostic.anchorSpan().start()).isZero();
            assertThat(diagnostic.anchorSpan().end()).isEqualTo(9);
        });
        assertThat(trailingComment.diagnostics(unit.id())).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0002");
            assertThat(diagnostic.anchorSpan().start()).isZero();
            assertThat(diagnostic.anchorSpan().end()).isEqualTo(17);
        });
    }

    /**
     * Accepts the highest supported minor version and rejects the next one.
     */
    @Test
    @DisplayName("version 1.1 is supported and version 1.2 is not")
    void highestMinorVersion() {
        final SourceUnit highest = SourceUnit.standalone(SourceText.of("a.ini", "#xini 1.1\n"));
        final SourceUnit next = SourceUnit.standalone(SourceText.of("a.ini", "#xini 1.2\n"));

        assertThat(XiniLanguage.detectLevel(highest.text(), null, "a.ini").level()).isEqualTo(XiniLevel.XINI);
        assertThat(XiniLanguage.detectLevel(highest.text(), null, "a.ini").diagnostics(highest.id())).isEmpty();
        assertThat(XiniLanguage.detectLevel(next.text(), null, "a.ini").diagnostics(next.id())).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.code().id()).isEqualTo("XINI0001"));
    }

    @Test
    @DisplayName("valid markers and forced XINI produce no detection diagnostic")
    void omitsDiagnosticsWhenNoRuleRequiresOne() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("a.ini", "#xini 1\n"));

        assertThat(XiniLanguage.detectLevel(unit.text(), null, "a.ini").diagnostics(unit.id())).isEmpty();
        assertThat(XiniLanguage.detectLevel(unit.text(), XiniLevel.XINI, "a.ini").diagnostics(unit.id())).isEmpty();
        assertThat(XiniLanguage.detectLevel(SourceText.of("a.ini", ""), null, "a.ini").diagnostics(unit.id()))
                .isEmpty();
    }

    @Test
    @DisplayName("extensions reject trailing blanks, suffixes and non-ASCII lookalikes")
    void extensionsRequireExactAsciiSuffixes() {
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.xini ").reason())
                .isEqualTo(LevelDetection.Reason.DEFAULT);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.xini.bak").reason())
                .isEqualTo(LevelDetection.Reason.DEFAULT);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.ını").reason())
                .isEqualTo(LevelDetection.Reason.DEFAULT);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.ini").reason())
                .isEqualTo(LevelDetection.Reason.EXTENSION);
    }

    @Test
    @DisplayName("forced levels report malformed and unsupported markers with their selected diagnostic")
    void forcedLevelsRetainMarkerFailures() {
        final SourceUnit malformedUnit = SourceUnit.standalone(SourceText.of("a.ini", "#xini one"));
        final SourceUnit unsupportedUnit = SourceUnit.standalone(SourceText.of("a.ini", "#xini 1.4"));

        final LevelDetection forcedIni = XiniLanguage.detectLevel(malformedUnit.text(), XiniLevel.INI, "a.ini");
        final LevelDetection forcedXini = XiniLanguage.detectLevel(malformedUnit.text(), XiniLevel.XINI, "a.ini");

        assertThat(forcedIni.diagnostics(malformedUnit.id())).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI0007");
        assertThat(forcedXini.diagnostics(malformedUnit.id())).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI0002");
        assertThat(XiniLanguage.detectLevel(unsupportedUnit.text(), null, "a.ini").diagnostics(unsupportedUnit.id()))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("unsupported XINI version `1.4`; this library supports up to `1.1`"));
    }

    @Test
    @DisplayName("decoder marks, exact suffixes and marker reasons remain distinct")
    void distinguishesDecoderMarksSuffixesAndMarkerReasons() {
        final SourceText decoderRemovedMark = SourceText.of("a.ini", Character.toString(0xFEFF) + "#xini 1", 3);
        final LevelDetection marker = XiniLanguage.detectLevel(SourceText.of("a.xini", "#xini"), null, "a.xini");

        assertThat(XiniLanguage.detectLevel(decoderRemovedMark, null, "a.ini").marker())
                .isEqualTo(LevelDetection.MarkerState.NONE);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, ".xini").level()).isEqualTo(XiniLevel.XINI);
        assertThat(XiniLanguage.detectLevel(SourceText.of("a", ""), null, "a.Xini").level()).isEqualTo(XiniLevel.XINI);
        assertThat(marker.level()).isEqualTo(XiniLevel.XINI);
        assertThat(marker.reason()).isEqualTo(LevelDetection.Reason.MARKER);
    }

    @Test
    @DisplayName("value equality, hashing and descriptions include marker offsets")
    void detectionsAreValues() {
        final SourceText text = SourceText.of("a", "#!x\n#xini 1\n");
        final LevelDetection first = XiniLanguage.detectLevel(text, null, null);
        final LevelDetection second = XiniLanguage.detectLevel(text, null, null);

        final LevelDetection atFirstLine = XiniLanguage.detectLevel(SourceText.of("a", "#xini 1\n"), null, null);
        final LevelDetection malformed = XiniLanguage.detectLevel(SourceText.of("a", "#xini one"), null, null);
        final LevelDetection none = XiniLanguage.detectLevel(SourceText.of("a", ""), null, null);

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second)
                .hasToString("LevelDetection[XINI, MARKER, VALID 1.0 @4..11]");
        assertThat(first.hashCode()).isNotEqualTo(atFirstLine.hashCode());
        assertThat(malformed).hasToString("LevelDetection[INI, DEFAULT, MALFORMED @0..9]");
        assertThat(none).hasToString("LevelDetection[INI, DEFAULT, NONE]");
        assertThatNullPointerException().isThrownBy(() -> first.diagnostics(null)).withMessage("unit");
        assertThatNullPointerException().isThrownBy(() -> XiniLanguage.detectLevel(null, null, null))
                .withMessage("text");
    }
}
