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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the host-selected separator for opaque INI section names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IniSectionSeparatorTest {

    @Test
    @DisplayName("the default keeps INI section and key names opaque")
    void defaultIsOpaque() {
        final XiniResolvedSnapshot snapshot = load("[www.example.org]\na.b = 1\n", -1, XiniProfile.INI_1);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(
                        XiniPath.of("www.example.org", "a.b")),
                () -> assertThat(snapshot.hasSection(XiniPath.of("www"))).isFalse());
    }

    @Test
    @DisplayName("a configured separator splits sections but never keys")
    void keysAreNeverSplit() {
        final XiniResolvedSnapshot snapshot = load("[server.http]\na.b = 1\n", '.', XiniProfile.INI_1);

        assertThat(snapshot.paths()).containsExactly(XiniPath.of("server", "http", "a.b"));
    }

    @Test
    @DisplayName("empty split parts report XINI1200 and define no entries")
    void emptyPartIsRejected() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[a..b]\nk = 1\n",
                options -> options.withIniSectionSeparator('.'));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).isEmpty(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1200"));
    }

    @Test
    @DisplayName("literal separator splitting preserves whitespace, depth and astral code points")
    void separatorSplittingPreservesNameBoundaries() {
        final XiniResolvedSnapshot whitespace = load("[a . b]\nk = 1\n", '.', XiniProfile.INI_1);
        final XiniResolvedSnapshot astral = load("[a😀b]\nk = 1\n", 0x1F600, XiniProfile.INI_1);
        final ModelLoads.Load leading = ModelLoads.load("app.ini", "[.a]\nk = 1\n",
                options -> options.withIniSectionSeparator('.'));
        final ModelLoads.Load trailing = ModelLoads.load("app.ini", "[a.]\nk = 1\n",
                options -> options.withIniSectionSeparator('.'));
        final ModelLoads.Load deep = ModelLoads.load("app.ini", "[a.b]\nk = 1\n", options -> options
                .withIniSectionSeparator('.').withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1)));
        final XiniResolvedSnapshot deepSnapshot = deep.evaluator().get(XiniModelQueries.SNAPSHOT, deep.key());

        assertAll(
                () -> assertThat(whitespace.paths()).containsExactly(XiniPath.of("a ", " b", "k")),
                () -> assertThat(astral.paths()).containsExactly(XiniPath.of("a", "b", "k")),
                () -> assertThat(astral.hasSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(astral.hasSection(XiniPath.of("a", "b"))).isTrue(),
                () -> assertThat(diagnostics(leading)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1200"),
                () -> assertThat(diagnostics(trailing)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1200"),
                () -> assertThat(diagnostics(deep)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0040"),
                () -> assertThat(deepSnapshot.isTruncated()).isTrue());
    }

    @Test
    @DisplayName("the separator applies under every INI profile")
    void separatorAppliesUnderEveryProfile() {
        for (final XiniProfile profile : XiniProfile.values()) {
            final XiniResolvedSnapshot snapshot = load("[a/b]\nk = 1\n", '/', profile);
            assertThat(snapshot.paths()).as(profile.id()).containsExactly(XiniPath.of("a", "b", "k"));
        }
    }

    @Test
    @DisplayName("XINI grammar ignores the INI separator option")
    void xiniLevelIgnoresTheSeparator() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a/b]\nk = 1\n",
                options -> options.withIniSectionSeparator('/'));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(snapshot.paths()).isEmpty(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0029"));
    }

    /**
     * Accumulates model diagnostics for one load.
     *
     * @param load prepared source load
     * @return diagnostics in report order
     */
    @org.jetbrains.annotations.NotNull
    private static java.util.List<de.splatgames.aether.nodes.diagnostic.Diagnostic> diagnostics(
            @org.jetbrains.annotations.NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Loads one INI source with a selected profile and separator.
     *
     * @param text complete source
     * @param separator separator code point, or negative for none
     * @param profile loader profile
     * @return resolved snapshot
     */
    @org.jetbrains.annotations.NotNull
    private static XiniResolvedSnapshot load(@org.jetbrains.annotations.NotNull final String text,
                                             final int separator,
                                             @org.jetbrains.annotations.NotNull final XiniProfile profile) {
        final ModelLoads.Load load = ModelLoads.load("app.ini", text, options -> {
            final var profiled = options.withProfile(profile);
            return separator < 0 ? profiled : profiled.withIniSectionSeparator(separator);
        });
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
    }
}
