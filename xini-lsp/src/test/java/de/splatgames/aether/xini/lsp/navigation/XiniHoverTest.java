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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.MarkupKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies hover on keys, sections and include paths of the model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniHoverTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the fixtures.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    @Test
    @DisplayName("a key shows its file, its name, its value and the type that its value has")
    void keyShowsTypeValueAndLine() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\na = 1\n")) {
            final Hover hover = hover(fixture, 8);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(8, 9));
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    a
                    ```

                    ---

                    **Value:** `1`

                    **Type:** `int`

                    *a.xini, line 2*""");
        }
    }

    @Test
    @DisplayName("a caret right after the name and a caret on the value hit the same key")
    void caretAfterNameAndOnValueHitTheKey() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\na = 1\n")) {
            final Hover afterName = hover(fixture, 9);
            final Hover onValue = hover(fixture, 12);
            assertThat(afterName).isNotNull();
            assertThat(afterName.range()).isEqualTo(TextRange.of(8, 9));
            assertThat(onValue).isNotNull();
            assertThat(onValue.range()).isEqualTo(TextRange.of(12, 13));
            assertThat(onValue.contents()).isEqualTo(afterName.contents());
        }
    }

    @Test
    @DisplayName("a written type and the modifiers stand at the name, as in the file")
    void annotationAndModifiers() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nread-only port: int = 8080\n")) {
            final Hover hover = hover(fixture, 18);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(18, 22));
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    read-only port: int
                    ```

                    ---

                    **Value:** `8080`

                    *a.xini, line 2*""");
        }
    }

    @Test
    @DisplayName("a script value is described, never evaluated")
    void scriptValueIsNotEvaluated() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#scripts allow\nn: int = ${ 1 + 2 }\n")) {
            final Hover hover = hover(fixture, 23);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    n: int
                    ```

                    ---

                    **Value:** computed by a script

                    *a.xini, line 3*""");
        }
    }

    @Test
    @DisplayName("names of built-ins in an INI-level file are text")
    void iniLevelBuiltInNamesAreText() {
        final String text = "[s]\nk: u16 = max(1, 2)\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.ini", text)) {
            for (int offset = 0; offset <= text.length(); offset++) {
                final Hover hover = hover(fixture, offset);
                assertThat(hover == null ? "" : hover.contents().value()).as("offset %d", offset)
                        .doesNotContain("xini:prelude").doesNotContain("Since XINI");
            }
        }
    }

    @Test
    @DisplayName("a key at INI level is text")
    void iniLevelKeyIsText() {
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.ini", "[s]\nk = 1\n")) {
            final Hover hover = hover(fixture, 4);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(4, 5));
            assertThat(hover.contents().value()).isEqualTo("""
                    a.ini › \\[s\\]

                    ```xini
                    k
                    ```

                    ---

                    **Value:** `1`

                    **Type:** `text`

                    *a.ini, line 2*""");
        }
    }

    @Test
    @DisplayName("a section shows its path, modifiers and defining line")
    void sectionShowsPath() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\nfinal [db]\nhost = \"h\"\n")) {
            final Hover hover = hover(fixture, 15);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(15, 17));
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    final [db]
                    ```

                    *a.xini, line 2*""");
        }
    }

    @Test
    @DisplayName("an override lists the occurrence it overrides in the included file")
    void overrideListsLowerOccurrence() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nx = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(
                ROOT, "#xini 1\n#include 'b.xini'\nx = 2\n", XiniLanguageFeatures.create(), disk)) {
            final Hover hover = hover(fixture, 26);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    x
                    ```

                    ---

                    **Value:** `2`

                    **Type:** `int`

                    **Overrides:** b.xini, line 2

                    *a.xini, line 3*""");
        }
    }

    @Test
    @DisplayName("an include path names the resolved file or the failure")
    void includePathNamesTarget() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nx = 1\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n#include 'b.xini'\n#include 'm.xini'\n",
                XiniLanguageFeatures.create(), disk)) {
            final Hover found = hover(fixture, 18);
            assertThat(found).isNotNull();
            assertThat(found.range()).isEqualTo(TextRange.of(17, 25));
            assertThat(found.contents().value()).isEqualTo("""
                    ```xini
                    #include "b.xini"
                    ```

                    *b.xini*""");
            final Hover missing = hover(fixture, 36);
            assertThat(missing).isNotNull();
            assertThat(missing.range()).isEqualTo(TextRange.of(35, 43));
            assertThat(missing.contents().value()).isEqualTo("""
                    ```xini
                    #include "m.xini"
                    ```

                    ---

                    Not found.""");
        }
    }

    @Test
    @DisplayName("empty, header-only and INI documents have no hover where no name is, only the marker explains itself")
    void noHoverWithoutSite() {
        for (final String text : new String[] {"", "#xini 1\n", "#xini 1\n#scripts allow\n", "; c\n[s]\nk=v\n"}) {
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/e.xini", text)) {
                final Hover start = hover(fixture, 0);
                if (text.startsWith("#xini")) {
                    assertThat(start).as(text).isNotNull();
                    assertThat(start.contents().value()).as(text)
                            .isEqualTo("""
                                    ```xini
                                    #xini
                                    ```

                                    ---

                                    The version of the language this file is written in.""");
                } else {
                    assertThat(start).as(text).isNull();
                }
                assertThat(hover(fixture, text.length())).as(text).isNull();
            }
        }
    }

    @Test
    @DisplayName("a second identical request gives an equal result")
    void requestsAreDeterministic() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1\n[s]\na = \"v\"\n")) {
            final Hover first = hover(fixture, 12);
            assertThat(first).isNotNull();
            assertThat(hover(fixture, 12)).isEqualTo(first);
        }
    }

    @Test
    @DisplayName("sections at the default path depth hover, deeper ones answer without failing")
    void deepSectionsHover() {
        final StringBuilder path = new StringBuilder("s0");
        for (int level = 1; level < 31; level++) {
            path.append(".s").append(level);
        }
        final String text = "#xini 1\n[" + path + "]\nk = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover section = hover(fixture, 9);
            assertThat(section).isNotNull();
            assertThat(section.contents().value()).contains("\n[" + path + "]\n");
            final Hover key = hover(fixture, text.length() - 6);
            assertThat(key).isNotNull();
            assertThat(key.contents().value()).startsWith("a.xini › \\[" + path + "\\]\n\n```xini\nk\n```\n");
        }
        for (int level = 31; level < 64; level++) {
            path.append(".s").append(level);
        }
        final String deep = "#xini 1\n[" + path + "]\nk = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, deep)) {
            // 64 segments exceed the default path depth of 32: the model rejects the path, so no site exists there.
            assertThat(hover(fixture, 9)).isNull();
            assertThat(hover(fixture, deep.length() - 6)).isNull();
            for (int offset = 0; offset <= deep.length(); offset += 7) {
                final Hover hover = hover(fixture, offset);
                if (hover != null) {
                    assertThat(hover.range().end()).isLessThanOrEqualTo(deep.length());
                }
            }
        }
    }

    /**
     * Requests hover in the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @param offset UTF-16 caret offset
     * @return the host's hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
    }
}
