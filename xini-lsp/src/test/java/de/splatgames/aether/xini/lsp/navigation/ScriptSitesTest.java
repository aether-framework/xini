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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies hover and references of the sites inside script bodies: key reads, calls and the names of items.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ScriptSitesTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Key {@code a} at 23, read as {@code root.a} at {@code [36,42)} and {@code [52,58)}.
     */
    private static final String READS = "#xini 1\n#scripts allow\na = 1\nb = ${ root.a }\nc = ${ root.a + 1 }\n";

    /**
     * Function {@code f} named at 35 and called at 60, 73 and 79.
     */
    private static final String CALLS =
            "#xini 1\n#scripts allow\nscript { fn f() -> int = 1; }\nb = ${ f() }\nc = ${ f() + f() }\n";

    @Test
    @DisplayName("a section read shows the section, goes to its header and is a reference of it")
    void sectionReadNamesSection() {
        final String text = "#xini 1\n#scripts allow\n[server]\nport = 1\n[use]\nv = ${ root.server.has(\"port\") }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture, 62);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).startsWith("a.xini\n\n```xini\n[server]\n```\n");
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), 62), Cancellation.none()))
                    .extracting(NavigationTarget::focusRange).containsExactly(TextRange.of(24, 30));
            final List<FileRange> reads = references(fixture, 25, false);
            assertThat(reads).hasSize(1);
            assertThat(reads.getFirst().range().end()).isEqualTo(65);
            assertThat(references(fixture, 25, true)).hasSize(2);
        }
    }

    @Test
    @DisplayName("a key read shows the hover of the key it reads, on the range of the read")
    void readShowsKeyHover() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, READS)) {
            final Hover hover = hover(fixture, 41);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(36, 42));
            assertThat(hover.contents().value()).isEqualTo(
                    "a.xini\n\n```xini\na\n```\n\n---\n\n**Value:** `1`\n\n**Type:** `int`\n\n*a.xini, line 3*");
        }
    }

    @Test
    @DisplayName("a call shows kind, signature and defining line of its function")
    void callShowsFunction() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, CALLS)) {
            final Hover hover = hover(fixture, 60);
            assertThat(hover).isNotNull();
            assertThat(hover.range()).isEqualTo(TextRange.of(60, 61));
            assertThat(hover.contents().value())
                    .isEqualTo("a.xini\n\n```xini\nfn f() -> int\n```\n\n*a.xini, line 3*");
            final Hover name = hover(fixture, 35);
            assertThat(name).isNotNull();
            assertThat(name.contents().value()).isEqualTo(hover.contents().value());
        }
    }

    @Test
    @DisplayName("references of a key list the reads, and the declaration only when asked for")
    void keyReferencesListReads() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, READS)) {
            assertThat(references(fixture, 23, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(36, 42), TextRange.of(52, 58));
            assertThat(references(fixture, 23, true)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(23, 24), TextRange.of(36, 42), TextRange.of(52, 58));
            assertThat(references(fixture, 41, true)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(23, 24), TextRange.of(36, 42), TextRange.of(52, 58));
        }
    }

    @Test
    @DisplayName("references of a function list every call, and its name only when asked for")
    void functionReferencesListCalls() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, CALLS)) {
            assertThat(references(fixture, 60, false)).extracting(FileRange::range)
                    .containsExactlyInAnyOrder(TextRange.of(60, 61), TextRange.of(73, 74), TextRange.of(79, 80));
            assertThat(references(fixture, 35, true)).extracting(FileRange::range).containsExactlyInAnyOrder(
                    TextRange.of(35, 36), TextRange.of(60, 61), TextRange.of(73, 74), TextRange.of(79, 80));
        }
    }

    @Test
    @DisplayName("a script nested at the parser's limit is walked without a stack overflow")
    void deepNestingIsWalked() {
        final int depth = 120;
        final String text = "#xini 1\n#scripts allow\nscript { fn f(x: int) -> int = x; }\nb = ${ "
                + "f(".repeat(depth) + "1" + ")".repeat(depth) + " }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int first = text.indexOf("f(f(");
            final int last = text.lastIndexOf("f(");
            for (final int offset : new int[] {first, last}) {
                final List<NavigationTarget> targets = fixture.analysis()
                        .definition(new FilePosition(fixture.file(), offset), Cancellation.none());
                assertThat(targets).as("offset %d", offset).extracting(NavigationTarget::focusRange)
                        .containsExactly(TextRange.of(35, 36));
            }
            assertThat(references(fixture, 35, true)).hasSize(depth + 1);
        }
    }

    @Test
    @DisplayName("nested built-in calls are walked up to the parser's limit, and beyond it without an exception")
    void deepBuiltInNestingIsWalked() {
        for (final int depth : new int[] {120, 500}) {
            final String text = "#xini 1\n#scripts allow\nb = ${ " + "max(".repeat(depth) + "1"
                    + ", 1)".repeat(depth) + " }\n";
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                final Hover first = hover(fixture, text.indexOf("max("));
                final Hover last = hover(fixture, text.lastIndexOf("max("));
                if (depth == 120) {
                    assertThat(first).isNotNull();
                    assertThat(last).isNotNull();
                    assertThat(last.contents()).isEqualTo(first.contents());
                }
                assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.none()))
                        .noneMatch(diagnostic -> diagnostic.toString().contains("PROVIDER_FAILED"));
            }
        }
    }

    @Test
    @DisplayName("a value that the checker wraps into an optional value writes no built-in name")
    void insertedConstructorIsNoSite() {
        final String text = "#xini 1\n#scripts allow\nscript { fn f(y: int) -> int? { let x: int? = y; x } }\n"
                + "a: int? = ${ 5 }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            for (int offset = 0; offset < text.length(); offset++) {
                final Hover hover = hover(fixture, offset);
                assertThat(hover == null ? "" : hover.contents().value()).as("offset %d", offset)
                        .doesNotContain("enum Option");
            }
        }
    }

    @Test
    @DisplayName("a document without a name has no references, and no hover but that of the marker")
    void noSiteGivesNothing() {
        final String[] texts = {"", "#xini 1\n#scripts allow\n", "#xini 1\n#scripts allow\nscript { }\n"};
        for (final String text : texts) {
            try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/e.xini", text)) {
                final Hover start = hover(fixture, 0);
                assertThat(start == null ? "" : start.contents().value()).as(text).isEqualTo(text.isEmpty() ? ""
                        : "```xini\n#xini\n```\n\n---\n\nThe version of the language this file is written in.");
                assertThat(hover(fixture, text.length())).as(text).isNull();
                assertThat(references(fixture, 0, true)).as(text).isEmpty();
                assertThat(references(fixture, text.length(), true)).as(text).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a second identical request gives an equal result")
    void requestsAreDeterministic() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, CALLS)) {
            final List<FileRange> first = references(fixture, 60, true);
            assertThat(first).isNotEmpty();
            assertThat(references(fixture, 60, true)).isEqualTo(first);
            assertThat(hover(fixture, 60)).isEqualTo(hover(fixture, 60));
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

    /**
     * Requests references in the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declarations are wanted
     * @return the host's references
     */
    @NotNull
    private static List<FileRange> references(@NotNull final XiniAnalysis fixture, final int offset,
                                              final boolean includeDeclaration) {
        return fixture.analysis().references(
                new FilePosition(fixture.file(), offset), includeDeclaration, Cancellation.none());
    }
}
