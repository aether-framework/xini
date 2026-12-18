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

package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the exact stable text forms produced from model loads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModelSnapshotsTest {

    @Test
    @DisplayName("escaping leaves printable ASCII and inner blanks alone")
    void escapeLeavesPrintableAsciiAlone() {
        assertThat(ModelSnapshots.escape("a b~!")).isEqualTo("a b~!");
    }

    @Test
    @DisplayName("escaping doubles every backslash without interpreting escape-shaped text")
    void escapeDoublesTheBackslash() {
        assertThat(ModelSnapshots.escape("C:\\temp\\")).isEqualTo("C:\\\\temp\\\\");
        assertThat(ModelSnapshots.escape("\\u0041")).isEqualTo("\\\\u0041");
    }

    @Test
    @DisplayName("escaping writes every other code point by uppercase number")
    void escapeWritesEveryOtherCodePointByNumber() {
        assertThat(ModelSnapshots.escape("\t\n\r\0\u007F\u0085\u00A0\u00E9\u2028\uFEFF\uD83D\uDE00"))
                .isEqualTo("\\u{0009}\\u{000A}\\u{000D}\\u{0000}\\u{007F}\\u{0085}"
                        + "\\u{00A0}\\u{00E9}\\u{2028}\\u{FEFF}\\u{1F600}");
        assertThat(ModelSnapshots.escape("\uD800")).isEqualTo("\\u{D800}");
    }

    @Test
    @DisplayName("escaping protects a blank only when it is at a field edge")
    void escapeProtectsABlankAtTheEdge() {
        assertThat(ModelSnapshots.escape(" x ")).isEqualTo("\\u{0020}x\\u{0020}");
        assertThat(ModelSnapshots.escape(" ")).isEqualTo("\\u{0020}");
        assertThat(ModelSnapshots.escape("a b")).isEqualTo("a b");
        assertThat(ModelSnapshots.escape("")).isEmpty();
    }

    @Test
    @DisplayName("the example file mapping contains its six declarations in file order")
    void mappingOfTheExampleFile() {
        final IniLoad load = IniModel.loadText("""
                ; settings
                name = demo
                [paths]
                home = "C:\\Users\\bob"
                tmp=C:\\temp\\
                tmp = D:\\temp
                [*.md]
                indent size = 2
                flag
                """);

        assertThat(ModelSnapshots.mapping(load)).isEqualTo("""
                \tname\t0\t=demo
                paths\thome\t0\t=C:\\\\Users\\\\bob
                paths\ttmp\t0\t=C:\\\\temp\\\\
                paths\ttmp\t1\t=D:\\\\temp
                *.md\tindent size\t0\t=2
                *.md\tflag\t0\t-
                """);
    }

    @Test
    @DisplayName("mapping distinguishes no value, empty value and a dash value")
    void mappingDistinguishesNoValueFromTheEmptyValue() {
        final IniLoad load = IniModel.loadText("key =\nflag\ndash = -\n");

        assertThat(ModelSnapshots.mapping(load)).isEqualTo("\tkey\t0\t=\n\tflag\t0\t-\n\tdash\t0\t=-\n");
    }

    @Test
    @DisplayName("mapping counts occurrences per section and retains interleaved file order")
    void mappingCountsOccurrencesPerSectionAndKeyInFileOrder() {
        final IniLoad load = IniModel.loadText("[s]\na = 1\n[t]\na = 2\n[s]\na = 3\nb = 4\na = 5\n");

        assertThat(ModelSnapshots.mapping(load)).isEqualTo("""
                s\ta\t0\t=1
                t\ta\t0\t=2
                s\ta\t1\t=3
                s\tb\t0\t=4
                s\ta\t2\t=5
                """);
    }

    @Test
    @DisplayName("mapping of a failed load is empty")
    void mappingOfAFailedLoadIsEmpty() {
        assertThat(ModelSnapshots.mapping(IniModel.load(new byte[] {0x61, 0x3D, (byte) 0xC3}))).isEmpty();
    }

    @Test
    @DisplayName("diagnostic listings sort by line before code")
    void diagnosticsAreSortedByLineThenCode() {
        final IniLoad load = IniModel.loadText("""
                ; settings
                name = demo
                [paths]
                home = "C:\\Users\\bob"
                tmp=C:\\temp\\
                tmp = D:\\temp
                [*.md]
                indent size = 2
                flag
                """);

        assertThat(ModelSnapshots.diagnostics(load))
                .isEqualTo("warning XINI1202 6\nwarning XINI0022 9\n");
    }

    @Test
    @DisplayName("diagnostic listings order codes when two diagnostics share a line")
    void diagnosticsOrderCodesOnTheSameLine() {
        final IniLoad load = IniModel.loadText("flag\nflag\n");

        assertThat(ModelSnapshots.diagnostics(load))
                .isEqualTo("warning XINI0022 1\nwarning XINI0022 2\nwarning XINI1202 2\n");
    }

    @Test
    @DisplayName("a malformed encoded input has a locationless diagnostic listing")
    void diagnosticsOfMalformedInputHaveNoLine() {
        assertThat(ModelSnapshots.diagnostics(IniModel.load(new byte[] {0x61, 0x3D, (byte) 0xC3})))
                .isEqualTo("error XINI0010 -\n");
    }

    @Test
    @DisplayName("a clean file has empty diagnostic forms")
    void diagnosticsAndHumanOfACleanFileAreEmpty() {
        final IniLoad load = IniModel.loadText("a = 1\n");

        assertThat(ModelSnapshots.diagnostics(load)).isEmpty();
        assertThat(ModelSnapshots.human(load)).isEmpty();
    }

    @Test
    @DisplayName("human diagnostics render in source order")
    void humanRendersInFileOrder() {
        final IniLoad load = IniModel.loadText("a = 1\nb = 2\na = 3\nflag\n");
        final String human = ModelSnapshots.human(load);

        assertThat(human.indexOf("XINI1202")).isLessThan(human.indexOf("XINI0022"));
    }

    @Test
    @DisplayName("snapshot methods reject null arguments")
    void rejectsNull() {
        assertThatThrownBy(() -> ModelSnapshots.escape(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("text");
        assertThatThrownBy(() -> ModelSnapshots.mapping(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("load");
        assertThatThrownBy(() -> ModelSnapshots.diagnostics(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("load");
        assertThatThrownBy(() -> ModelSnapshots.human(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("load");
    }
}
