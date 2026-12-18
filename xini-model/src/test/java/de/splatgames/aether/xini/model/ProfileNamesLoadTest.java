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
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the names, winners and duplicate reports of loads under each INI profile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProfileNamesLoadTest {

    @Test
    @DisplayName("windows merges spellings, the first value wins and a repeated section defines nothing")
    void windowsMergesSpellings() {
        final ModelLoads.Load load = load(
                "[Server]\nPort = 1\nPORT = 2\n[other]\nx = 0\n[SERVER]\nport = 3\nHost = h\n",
                XiniProfile.WINDOWS, -1);
        final XiniResolvedSnapshot snapshot = snapshot(load);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactlyInAnyOrder(XiniPath.of("Server", "Port"),
                        XiniPath.of("other", "x")),
                () -> assertThat(snapshot.hasSection(XiniPath.of("SERVER"))).isFalse(),
                () -> assertThat(text(snapshot, XiniPath.of("Server", "Port"))).isEqualTo("1"),
                () -> assertThat(codes(load)).containsExactly("XINI1221", "XINI1202"));
    }

    @Test
    @DisplayName("windows reads root keys from the first empty header only")
    void windowsRootKeys() {
        final ModelLoads.Load load = load("r = 0\nb = 0\n[]\nb = 2\n[ ]\nc = 3\nB = 4\n", XiniProfile.WINDOWS, -1);
        final XiniResolvedSnapshot snapshot = snapshot(load);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("b")),
                () -> assertThat(text(snapshot, XiniPath.of("b"))).isEqualTo("2"),
                () -> assertThat(codes(load)).containsExactly("XINI1222", "XINI1218", "XINI1221"));
    }

    @Test
    @DisplayName("windows ignores a section that repeats a separated name")
    void windowsRepeatedSeparatedName() {
        final XiniResolvedSnapshot snapshot = snapshot(load("[a.b]\nx = 1\n[a]\ny = 2\n[A.B]\nz = 3\n",
                XiniProfile.WINDOWS, '.'));

        assertThat(snapshot.paths()).containsExactlyInAnyOrder(XiniPath.of("a", "b", "x"), XiniPath.of("a", "y"));
    }

    @Test
    @DisplayName("windows takes the first occurrence that has a value")
    void windowsFirstValue() {
        final ModelLoads.Load later = load("[s]\nflag\nflag = 1\nflag = 2\n", XiniProfile.WINDOWS, -1);
        final ModelLoads.Load empty = load("[s]\nflag\nflag =\nflag = 2\n", XiniProfile.WINDOWS, -1);
        final ModelLoads.Load none = load("[s]\nflag\nFLAG\n", XiniProfile.WINDOWS, -1);
        final XiniPath path = XiniPath.of("s", "flag");
        final ResolvedEntry entry = Objects.requireNonNull(snapshot(later).find(path), "entry");

        assertAll(
                () -> assertThat(text(snapshot(later), path)).isEqualTo("1"),
                () -> assertThat(entry.provenance()).hasSize(3),
                () -> assertThat(entry.winner()).isSameAs(entry.provenance().get(1)),
                () -> assertThat(codes(later)).containsExactly("XINI1202", "XINI1202"),
                () -> assertThat(text(snapshot(empty), path)).isEmpty(),
                () -> assertThat(Objects.requireNonNull(snapshot(none).find(path), "entry").value()).isNull());
    }

    @Test
    @DisplayName("a first value that its type refuses is not replaced by a later one")
    void windowsRefusedFirstValue() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n#include 'local.ini'\n",
                "base.xini", "#xini 1\n[s]\nint port = 1\n",
                "local.ini", "[s]\nport\nport = abc\nport = 5\n"), "input.xini",
                options -> options.withProfile(XiniProfile.WINDOWS));
        final ResolvedEntry entry = Objects.requireNonNull(
                snapshot(load).find(XiniPath.of("s", "port")), "entry");

        assertThat(entry.winner()).hasToString("KeyProvenance[mem:/local.ini:3:1, #1, winner]");
    }

    @Test
    @DisplayName("a kind change is judged by the first occurrence that has a value")
    void windowsKindChange() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n#include 'local.ini'\n",
                "base.xini", "#xini 1\n[s]\nt = true\n",
                "local.ini", "[s]\nt\nt = yes\n"), "input.xini",
                options -> options.withProfile(XiniProfile.WINDOWS));

        assertThat(codes(load)).contains("XINI1114");
    }

    @Test
    @DisplayName("windows joins sections below differently spelled parents")
    void windowsSeparatorTree() {
        final XiniResolvedSnapshot snapshot = snapshot(load(
                "[Server.A]\nx = 1\n[server.b]\ny = 2\n", XiniProfile.WINDOWS, '.'));

        assertThat(snapshot.paths()).containsExactlyInAnyOrder(
                XiniPath.of("Server", "A", "x"), XiniPath.of("Server", "b", "y"));
    }

    @Test
    @DisplayName("configparser keys are lower case below sections that keep their case")
    void configparserLowerCaseKeys() {
        final ModelLoads.Load load = load("[Main]\nPORT = 1\nStraße = 2\n[MAIN]\nPort = 3\n",
                XiniProfile.CONFIGPARSER, -1);

        assertAll(
                () -> assertThat(snapshot(load).paths()).containsExactlyInAnyOrder(XiniPath.of("Main", "port"),
                        XiniPath.of("Main", "straße"), XiniPath.of("MAIN", "port")),
                () -> assertThat(codes(load)).isEmpty());
    }

    @Test
    @DisplayName("a configparser duplicate in a section is reported once, as the parser's error")
    void configparserDuplicateIsReportedOnce() {
        final ModelLoads.Load load = load("[s]\nkey = 1\nKEY = 2\n", XiniProfile.CONFIGPARSER, -1);
        final ModelLoads.Load split = load("[a.b]\nkey = 1\nkey = 2\n", XiniProfile.CONFIGPARSER, '.');

        assertAll(
                () -> assertThat(snapshot(load).paths()).containsExactly(XiniPath.of("s", "key")),
                () -> assertThat(codes(load)).containsExactly("XINI1216"),
                () -> assertThat(codes(split)).containsExactly("XINI1216"));
    }

    @Test
    @DisplayName("a configparser duplicate in the root section keeps the model's warning")
    void configparserRootDuplicateIsReported() {
        assertAll(
                () -> assertThat(codes(load("key = 1\nKEY = 2\n", XiniProfile.CONFIGPARSER, -1)))
                        .filteredOn("XINI1202"::equals).hasSize(1),
                () -> assertThat(codes(load("[]\nkey = 1\nKEY = 2\n", XiniProfile.CONFIGPARSER, -1)))
                        .filteredOn("XINI1202"::equals).hasSize(1));
    }

    @Test
    @DisplayName("the reference profile keeps differently spelled names apart")
    void referenceProfileIsUnchanged() {
        final ModelLoads.Load load = load("[S]\nKey = 1\nkey = 2\n[s]\nKey = 3\nKey = 4\n", XiniProfile.INI_1, -1);

        assertAll(
                () -> assertThat(snapshot(load).paths()).containsExactlyInAnyOrder(XiniPath.of("S", "Key"),
                        XiniPath.of("S", "key"), XiniPath.of("s", "Key")),
                () -> assertThat(text(snapshot(load), XiniPath.of("s", "Key"))).isEqualTo("4"),
                () -> assertThat(codes(load)).filteredOn("XINI1202"::equals).hasSize(1));
    }

    @Test
    @DisplayName("a declaration keeps the span of the spelling the file writes")
    void spansStayThoseOfTheFile() {
        final String source = "[S]\nKey = 1\nKEY = 2\n[s]\nkey = 3\n";
        final ModelLoads.Load load = load(source, XiniProfile.WINDOWS, -1);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));

        assertThat(entries.find(XiniPath.of("S", "Key")))
                .extracting(declaration -> source.substring(
                        declaration.keySpan().start(), declaration.keySpan().end()))
                .containsExactly("Key", "KEY");
    }

    /**
     * Prepares one INI load under a profile.
     *
     * @param text INI text
     * @param profile INI profile
     * @param separator section-name separator or {@code -1}
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final String text, @NotNull final XiniProfile profile,
                                        final int separator) {
        return ModelLoads.load("app.ini", text, options -> separator < 0 ? options.withProfile(profile)
                : options.withProfile(profile).withIniSectionSeparator(separator));
    }

    /**
     * Resolves a load.
     *
     * @param load load fixture
     * @return resolved snapshot
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
    }

    /**
     * Returns the codes one load reports, in report order.
     *
     * @param load load fixture
     * @return diagnostic codes
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns the winning text of one path.
     *
     * @param snapshot resolved snapshot
     * @param path key path
     * @return winning text
     */
    @NotNull
    private static String text(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        final ResolvedEntry entry = Objects.requireNonNull(snapshot.find(path), "entry");
        return ((XiniValue.Text) Objects.requireNonNull(entry.value(), "value")).value();
    }
}
