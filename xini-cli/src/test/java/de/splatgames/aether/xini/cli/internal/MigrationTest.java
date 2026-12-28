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


package de.splatgames.aether.xini.cli.internal;

import org.junit.jupiter.params.provider.ValueSource;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the rewrite rules of {@link Migration} against literal expected texts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MigrationTest {

    /**
     * Lists inputs, their profile and the exact migrated text.
     *
     * @return profile, input and expected output per case
     */
    @NotNull
    static Stream<Arguments> rewrites() {
        return Stream.of(
                Arguments.of(XiniProfile.INI_1, "port = 1 ; note\n", "#xini 1\nport = '1 ; note'\n"),
                Arguments.of(XiniProfile.INI_1, "p = \"C:\\x\"\n", "#xini 1\np = C:\\x\n"),
                Arguments.of(XiniProfile.INI_1, "[server.http]\nport = 1\n", "#xini 1\n[\"server.http\"]\nport = 1\n"),
                Arguments.of(XiniProfile.INI_1, "indent size = 2\n", "#xini 1\n\"indent size\" = 2\n"),
                Arguments.of(XiniProfile.INI_1, "read-only port = 1\n", "#xini 1\n\"read-only port\" = 1\n"),
                Arguments.of(XiniProfile.INI_1, "flag\n", "#xini 1\nflag =\n"),
                Arguments.of(XiniProfile.INI_1, "a = 1\na = 2\n", "#xini 1\n;a = 1\na = 2\n"),
                Arguments.of(XiniProfile.INI_1, "#include 'x'\nk = v\n", "#xini 1\n;#include 'x'\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "#[x]\nk = v\n", "#xini 1\n;#[x]\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "#![x]\nk = v\n", "#xini 1\n;#![x]\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "[s]\n  #[x]\nk = v\n", "#xini 1\n[s]\n;  #[x]\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "\uFEFF#![x]\nk = v\n", "#xini 1\n;\\u{FEFF}#![x]\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "# note\nk = v\n", "#xini 1\n# note\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "d = 40t\n", "#xini 1\nd = 40t\n"),
                Arguments.of(XiniProfile.INI_1, "[s]\r\nb = 2\r\n\u001A", "#xini 1\r\n[s]\r\nb = 2\r\n;\\u{1A}"),
                Arguments.of(XiniProfile.INI_1, "a = 1\r\n[s]\r\nb = 2\r\n", "#xini 1\r\na = 1\r\n[s]\r\nb = 2\r\n"),
                Arguments.of(XiniProfile.INI_1, "#!/usr/bin/env app\nk = v\n", "#!/usr/bin/env app\n#xini 1\nk = v\n"),
                Arguments.of(XiniProfile.INI_1, "a = 1\n[s]\nb = 2\n[]\nc = 3\n",
                        "#xini 1\na = 1\nc = 3\n[s]\nb = 2\n;[]\n"),
                Arguments.of(XiniProfile.INI_1, "host: example.org\n", "#xini 1\n\"host: example.org\" =\n"),
                Arguments.of(XiniProfile.INI_1, "title = \"x\"\n", "#xini 1\ntitle = x\n"),
                Arguments.of(XiniProfile.INI_1, "list = a\n    b\n", "#xini 1\nlist = a\nb =\n"),
                Arguments.of(XiniProfile.INI_1, "k = it's\n", "#xini 1\nk = it's\n"),
                Arguments.of(XiniProfile.INI_1, "k = ' x\n", "#xini 1\nk = \"' x\"\n"),
                Arguments.of(XiniProfile.INI_1, "k = [1, 2]\n", "#xini 1\nk = '[1, 2]'\n"),
                Arguments.of(XiniProfile.INI_1, "k = ${HOME}\n", "#xini 1\nk = '${HOME}'\n"),
                Arguments.of(XiniProfile.INI_1, "k = <redacted>\n", "#xini 1\nk = '<redacted>'\n"),
                Arguments.of(XiniProfile.INI_1, "k = <redacted> x\n", "#xini 1\nk = <redacted> x\n"),
                Arguments.of(XiniProfile.WINDOWS, "[s]\n#debug = 1\n", "#xini 1\n[s]\n\"#debug\" = 1\n"),
                Arguments.of(XiniProfile.WINDOWS, "k = v\n[s]\na = 1\n", "#xini 1\n;k = v\n[s]\na = 1\n"),
                Arguments.of(XiniProfile.WINDOWS, "[t] ; note\nk = v\n", "#xini 1\n[t]\nk = v\n"),
                Arguments.of(XiniProfile.WINDOWS, "a\tb\u0001c\n[t]\n", "#xini 1\n;a\tb\\u{1}c\n[t]\n"),
                Arguments.of(XiniProfile.WINDOWS, "[t]\nk = 1\nk = a\u0001\n", "#xini 1\n[t]\nk = 1\n;k = a\\u{1}\n"),
                Arguments.of(XiniProfile.WINDOWS, "[s]\na = 1\n[S]\nb = 2\n", "#xini 1\n[s]\na = 1\n[s]\n;b = 2\n"),
                Arguments.of(XiniProfile.WINDOWS, "[s]\nPort = 1\nport = 2\n", "#xini 1\n[s]\nPort = 1\n;port = 2\n"),
                Arguments.of(XiniProfile.WINDOWS, "[s]\ntitle = \"x\"\n", "#xini 1\n[s]\ntitle = x\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\nhost: example.org\n",
                        "#xini 1\n[s]\nhost = example.org\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\ntitle = \"x\"\n", "#xini 1\n[s]\ntitle = '\"x\"'\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\nlist = a\n    b\n", "#xini 1\n[s]\nlist = \"a\\nb\"\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\nlist = a\n  ; c\n  b\n",
                        "#xini 1\n[s]\nlist = \"a\\nb\"\n  ; c\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\nPort = 1\n", "#xini 1\n[s]\nport = 1\n"),
                Arguments.of(XiniProfile.CONFIGPARSER, "[s]\n#note\nk = v\n", "#xini 1\n[s]\n;#note\nk = v\n"));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("rewrites")
    @DisplayName("a file is rewritten into the exact expected XINI-level text")
    void rewrites(@NotNull final XiniProfile profile, @NotNull final String input, @NotNull final String expected) {
        assertThat(Migration.migrate(input, profile, Cancellation.NONE))
                .isEqualTo(new Migration.Text(expected));
    }

    @Test
    @DisplayName("a file with a level marker is refused with XINI7150")
    void markerIsRefused() {
        final Migration.Migrated result = Migration.migrate("#xini 1\nk = v\n", XiniProfile.INI_1, Cancellation.NONE);
        assertThat(result).isInstanceOfSatisfying(Migration.Refused.class, refused -> assertAll(
                () -> assertThat(refused.code()).isEqualTo(XiniCliCodes.ALREADY_XINI),
                () -> assertThat(refused.causes()).isEmpty()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini rocks", "#xini", "#xini(x)"})
    @DisplayName("a marker-like first line without a version is migrated as an ordinary comment")
    void markerLikeCommentIsMigrated(@NotNull final String line) {
        final Migration.Migrated result = Migration.migrate(line + "\n[a]\nk=v\n", XiniProfile.INI_1,
                Cancellation.NONE);
        assertThat(result).isInstanceOfSatisfying(Migration.Text.class, text -> assertAll(
                () -> assertThat(text.xini()).startsWith("#xini 1\n# xini" + line.substring(5) + "\n"),
                () -> assertThat(Xini.loader().tryLoad(XiniSource.text("out.xini", text.xini())).diagnostics())
                        .isEmpty()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1.", "#xini 01", "#xini 1 ; note"})
    @DisplayName("a marker with a version and a mistake is a XINI-level file")
    void brokenMarkerIsRefused(@NotNull final String line) {
        assertThat(Migration.migrate(line + "\nk = v\n", XiniProfile.INI_1, Cancellation.NONE))
                .isInstanceOfSatisfying(Migration.Refused.class,
                        refused -> assertThat(refused.code()).isEqualTo(XiniCliCodes.ALREADY_XINI));
    }

    @Test
    @DisplayName("a file with errors at INI level is refused with XINI7151 and carries the INI diagnostics")
    void iniErrorsAreRefused() {
        final Migration.Migrated result = Migration.migrate("[server\nk = v\n", XiniProfile.INI_1,
                Cancellation.NONE);
        assertThat(result).isInstanceOfSatisfying(Migration.Refused.class, refused -> assertAll(
                () -> assertThat(refused.code()).isEqualTo(XiniCliCodes.NOT_INI),
                () -> assertThat(refused.causes()).extracting(cause -> cause.code()).contains("XINI0020")));
    }

    @Test
    @DisplayName("a duplicate key under configparser is an INI error and is refused")
    void configparserDuplicateIsRefused() {
        assertThat(Migration.migrate("[s]\na = 1\nA = 2\n", XiniProfile.CONFIGPARSER, Cancellation.NONE))
                .isInstanceOfSatisfying(Migration.Refused.class,
                        refused -> assertThat(refused.code()).isEqualTo(XiniCliCodes.NOT_INI));
    }

    @Test
    @DisplayName("an empty file becomes the marker alone")
    void emptyFile() {
        assertThat(Migration.migrate("", XiniProfile.INI_1, Cancellation.NONE))
                .isEqualTo(new Migration.Text("#xini 1\n"));
    }
}
