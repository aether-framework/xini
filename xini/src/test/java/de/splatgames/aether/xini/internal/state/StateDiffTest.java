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

package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the comparison of two independently loaded states.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StateDiffTest {

    @Test
    @DisplayName("a blank line above modified, computed, typed and composite keys changes nothing")
    void blankLineChangesNothing() {
        final String body = """
                volatile n = 5
                c = ${ 1 + 1 }
                secret t = ${ "x" }
                deprecated("use n") d: int = 7
                open(app.prod) o = 1
                list = [[1, 2], [3]]
                map = {a = [1], b = [2, 3]}
                wait = 30s
                [section]
                final size = 4KiB
                """;

        assertThat(diff("#xini 1\n" + body, "#xini 1\n\n\n" + body)).isEmpty();
        assertThat(diff("#xini 1\n#scripts text\n" + body, "#xini 1\n#scripts text\n\n\n" + body)).isEmpty();
    }

    @Test
    @DisplayName("keys that swapped places are no change")
    void swappedKeysAreNoChange() {
        assertThat(diff("#xini 1\na = 1\nb = 2\n", "#xini 1\nb = 2\na = 1\n")).isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("an observable difference of one key is reported")
    @CsvSource(delimiter = '|', value = {
            "k = 1 | k = 2",
            "k = 1 | k = \"1\"",
            "k = 0x10 | k = 16",
            "k = [1, 2] | k = [1,2]",
            "k = 1 | k: int = 1",
            "k: long = 1 | k: int = 1",
            "secret k = \"a\" | k = \"a\"",
            "k = \"a\" | secret k = \"a\"",
            "secret k = \"a\" | secret k = \"b\"",
            "volatile k = 1 | k = 1",
            "deprecated(\"x\") k = 1 | deprecated(\"y\") k = 1",
            "open(app.x) k = 1 | open(app.y) k = 1",
            "open(app.x) k = 1 | open(app.x, app.y) k = 1",
            "open(app.x) k = 1 | open(\"app.x\") k = 1",
            "k = ${ 1 + 1 } | k = 2",
            "k: int? | k: int? = 1"
    })
    void observableDifferenceIsReported(@NotNull final String before, @NotNull final String after) {
        assertThat(diff("#xini 1\nx = 1\n" + before + "\n", "#xini 1\nx = 1\n" + after + "\n"))
                .containsExactly("k");
        assertThat(diff("#xini 1\nx = 1\n" + after + "\n", "#xini 1\nx = 1\n" + before + "\n"))
                .containsExactly("k");
    }

    @Test
    @DisplayName("another script text is reported where script texts are kept and is invisible where they are withheld")
    void scriptTextIsComparedWhereItIsKept() {
        final String before = "k = ${ 1 + 1 }\nsecret s = ${ 1 + 1 }\nsame = ${ 2 }\n";
        final String after = "k = ${ 1 + 2 }\nsecret s = ${ 1 + 2 }\nsame = ${ 2 }\n";

        assertThat(diff("#xini 1\n#scripts text\n" + before, "#xini 1\n#scripts text\n" + after))
                .containsExactly("k", "s");
        assertThat(diff("#xini 1\n#scripts deny\n" + before, "#xini 1\n#scripts deny\n" + after)).isEmpty();
    }

    @Test
    @DisplayName("changed, added and removed keys keep file order across sections")
    void changedAddedAndRemovedKeysKeepFileOrder() {
        final List<String> paths = diff("""
                #xini 1
                gone = 1
                a = 1
                r1 = 1
                r2 = 2
                same = 0
                r3 = 3
                [s]
                k = 1
                last = 1
                """, """
                #xini 1
                new = 1
                a = 2
                same = 0
                [s]
                k = 2
                [t]
                added = 1
                """);

        assertThat(paths).containsExactly("gone", "new", "a", "r1", "r2", "r3", "s.k", "s.last", "t.added");
    }

    @Test
    @DisplayName("a secret section classifies its keys anew")
    void secretSectionClassifiesItsKeysAnew() {
        assertThat(diff("#xini 1\n[s]\nk = \"a\"\n", "#xini 1\nsecret [s]\nk = \"a\"\n")).containsExactly("s.k");
    }

    @Test
    @DisplayName("an INI key without a value equals one with an empty value")
    void iniKeyWithoutValueEqualsEmptyValue() {
        assertThat(diffOf("app.ini", "flag\na = 1\n", "flag =\na = 1\n")).isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("a key declared without a value equals a missing key, whatever its declaration says")
    @CsvSource(delimiter = '|', value = {
            "k: int? | ''",
            "k: int? | k: long?",
            "k: int? | deprecated(\"x\") k: int?",
            "deprecated(\"x\") k: int? | ''"
    })
    void keyWithoutValueEqualsMissingKey(@NotNull final String before, @NotNull final String after) {
        assertThat(diff("#xini 1\nx = 1\n" + before + "\n", "#xini 1\nx = 1\n" + after + "\n")).isEmpty();
        assertThat(diff("#xini 1\nx = 1\n" + after + "\n", "#xini 1\nx = 1\n" + before + "\n")).isEmpty();
    }

    @Test
    @DisplayName("a text that only one level reads as a number, boolean or other literal is reported")
    void changedLevelIsReportedWhereItChangesTheReadValue() {
        final String ini = "k = 5\nflag = true\nword = hello\nnothing =\n";
        final String xini = "#xini 1\nk = \"5\"\nflag = \"true\"\nword = \"hello\"\nnothing = \"\"\n";

        assertThat(diffOf("a.ini", ini, xini)).containsExactly("k", "flag");
        assertThat(diffOf("a.ini", xini, ini)).containsExactly("k", "flag");
        assertThat(diffOf("a.ini", ini, "\n" + ini)).isEmpty();
    }

    @Test
    @DisplayName("a changed unit declaration changes every key of that quantity type")
    void changedUnitDeclarationChangesItsKeys() {
        final String keys = "\nk: Dist = 5km\nj: Dist = 5m\nn = 1\n";
        final String before = "#xini 1\nunit Dist { m = 1, km = 1000 }" + keys;

        assertThat(diff(before, "#xini 1\n\nunit Dist { m = 1, km = 1000 }" + keys)).isEmpty();
        assertThat(diff(before, "#xini 1\nunit Dist { m = 1, km = 2000 }" + keys)).containsExactly("k", "j");
        assertThat(diff(before, "#xini 1\nunit Dist { m = 1, hm = 100, km = 1000 }" + keys))
                .containsExactly("k", "j");
    }

    @Test
    @DisplayName("states of one text have no difference and an emptied file lists every key")
    void emptyResultAndEmptyFile() {
        assertThat(diff("#xini 1\n", "#xini 1\n")).isEmpty();
        assertThat(diff("#xini 1\na = 1\n[s]\nb = 1\n", "#xini 1\n")).containsExactly("a", "s.b");
    }

    /**
     * Compares two XINI texts.
     *
     * @param before earlier text
     * @param after later text
     * @return changed dotted paths
     */
    @NotNull
    private static List<String> diff(@NotNull final String before, @NotNull final String after) {
        return diffOf("app.xini", before, after);
    }

    /**
     * Compares two texts of one file name.
     *
     * @param file file name that selects the level
     * @param before earlier text
     * @param after later text
     * @return changed dotted paths
     */
    @NotNull
    private static List<String> diffOf(@NotNull final String file, @NotNull final String before,
                                       @NotNull final String after) {
        return StateDiff.changedPaths(load(file, before), load(file, after)).stream().map(Object::toString).toList();
    }

    /**
     * Loads one text that must be free of errors, with a host that grants the {@code text} mode.
     *
     * @param file file name
     * @param text file content
     * @return published state
     */
    @NotNull
    private static PublishedState load(@NotNull final String file, @NotNull final String text) {
        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults().withScriptFallback(ScriptMode.TEXT),
                LoadRoot.memory(file, name -> text.getBytes(StandardCharsets.UTF_8), null));
        assertThat(outcome.isLoaded())
                .withFailMessage(() -> "the text does not load: " + outcome.failure().message())
                .isTrue();
        return outcome.state();
    }
}
