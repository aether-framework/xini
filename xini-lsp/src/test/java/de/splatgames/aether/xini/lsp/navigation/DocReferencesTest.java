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
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the names in the documentation comments of a file lead to what they name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class DocReferencesTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * File that the open document includes.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Text of the included file.
     */
    private static final String OTHER = """
            #xini 1.1
            #module shop.base
            #scripts allow
            pub unit Weight: int { g = 1, kg = 1000g }
            script {
                pub enum Color { red, green }
                pub fn mix(a: int) -> int = a;
                pub fn blend(a: int) -> int = a;
            }
            [far]
            away = 1
            """;

    /**
     * Text of the open document. Each name in square brackets that a test asks for stands in it once.
     */
    private static final String TEXT = """
            #xini 1.1
            //! About [server.name] and [far].
            #include 'b.xini'
            #scripts allow
            unit Ticks: int { t = 1, sec = 20t }

            /// The outer one, unlike [server.port], in [Ticks].
            port = 1

            /// Holds [host], [self.name], [root.port], [Ticks::sec] and [server].
            [server]
            /// Beside [name], [super.port], [far.away], [int], [List::push], [shop.base], [nothing],
            /// [a](https://x.org), `[max]`, [ ], [x][y] and [port].
            ///
            /// @see min
            port = 80
            host = "h"
            name = "n"

            script {
                use shop.base::Color;
                use shop.base::blend as stir;

                /// One of [Level::low], [high], [next] and [Color::red].
                enum Level {
                    low,
                    /// More than [low].
                    high
                }

                impl Level {
                    /// Follows [Self], [level].
                    fn next(self) -> Level = self;
                }

                /// Takes [amount] of [Point::x] by [shop.base::mix], [shop.base::Color::green], [stir] or [half].
                ///
                /// @param amount what to take
                fn take(amount: int) -> int = half(amount);

                /// The opposite of [take()].
                fn half(value: int) -> int = value;

                struct Point { x: int }
            }
            """;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name in a comment leads to its declaration")
    @CsvSource(delimiter = '~', value = {
            "[server.^name] ~ name = \"n\"",
            "[^server.name] ~ [server]",
            "[^far] ~ [far]",
            "[server.^port] ~ port = 80",
            "[^Ticks] ~ unit Ticks: int { t = 1, sec = 20t }",
            "[^host] ~ host = \"h\"",
            "[self.^name] ~ name = \"n\"",
            "[root.^port] ~ port = 1",
            "[^Ticks::sec] ~ unit Ticks: int { t = 1, sec = 20t }",
            "[^server] ~ [server]",
            "[^name] ~ name = \"n\"",
            "[super.^port] ~ port = 1",
            "[far.^away] ~ away = 1",
            "[^port] ~ port = 80",
            "[Level::^low] ~ low,",
            "[^Level::low] ~ enum Level {",
            "[^high] ~ high",
            "[^next] ~ fn next(self) -> Level = self;",
            "[Color::^red] ~ pub enum Color { red, green }",
            "[^low] ~ low,",
            "[^amount] ~ fn take(amount: int) -> int = half(amount);",
            "@param ^amount ~ fn take(amount: int) -> int = half(amount);",
            "[Point::^x] ~ struct Point { x: int }",
            "[shop.base::^mix] ~ pub fn mix(a: int) -> int = a;",
            "[shop.base::Color::^green] ~ pub enum Color { red, green }",
            "[^stir] ~ pub fn blend(a: int) -> int = a;",
            "[^half] ~ fn half(value: int) -> int = value;",
            "[^take()] ~ fn take(amount: int) -> int = half(amount);",
            "[shop.^base] ~ #xini 1.1"})
    void declaration(@NotNull final String caret, @NotNull final String line) {
        try (XiniAnalysis fixture = open(TEXT)) {
            final List<NavigationTarget> targets = definition(fixture, caret(caret));
            assertThat(targets).hasSize(1);
            final String text = targets.getFirst().file().equals(fixture.file()) ? TEXT : OTHER;
            final int start = targets.getFirst().focusRange().start();
            final int end = text.indexOf('\n', start);
            assertThat(text.substring(text.lastIndexOf('\n', start - 1) + 1, end).strip()).isEqualTo(line);
            assertThat(hover(fixture, caret(caret))).isNotNull();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name of the library leads into the library")
    @CsvSource(delimiter = '~', value = {
            "[^int] ~ type int",
            "[List::^push] ~ fn push",
            "@see ^min ~ fn min"})
    void library(@NotNull final String caret, @NotNull final String head) {
        try (XiniAnalysis fixture = open(TEXT)) {
            assertThat(definition(fixture, caret(caret))).hasSize(1);
            final Hover hover = hover(fixture, caret(caret));
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).contains(head);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("text that names nothing leads nowhere")
    @CsvSource({"[^nothing]", "[^a](https", "`[^max]", "[x][^y]", "[^level]", "^Beside", "what ^to take"})
    void nowhere(@NotNull final String caret) {
        try (XiniAnalysis fixture = open(TEXT)) {
            assertThat(definition(fixture, caret(caret))).isEmpty();
            assertThat(hover(fixture, caret(caret))).isNull();
        }
    }

    @Test
    @DisplayName("the page of a key links the names of its comment by addresses that the server built")
    void page() {
        final String text = """
                #xini 1.1
                /// Below [limit], see [int], [nothing], [xini:x](xini:y#L1,1) and [limit](file:///etc/passwd).
                ///
                /// @see limit
                port = 80
                limit = 90
                """;
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("port ="));
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value())
                    .contains("Below [`limit`](<file:///w/a.xini#L6,1>), see [`int`](<xini:")
                    .contains(", `nothing`, ")
                    .contains("**See also:** [`limit`](<file:///w/a.xini#L6,1>)")
                    .doesNotContain("](<xini:y")
                    .doesNotContain("](xini:y")
                    .doesNotContain("](<file:///etc")
                    .doesNotContain("](file:///etc");
        }
    }

    @Test
    @DisplayName("a @see of very many parts stays text")
    void longSee() {
        final String text = "#xini 1.1\n/// @see " + "a::".repeat(100_000) + "a\nport = 80\n";
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("port ="));
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).doesNotContain("](");
        }
    }

    @Test
    @DisplayName("a file whose version has no documentation comments refers to nothing")
    void olderVersion() {
        final String text = "#xini 1\n/// See [b].\na = 1\nb = 2\n";
        try (XiniAnalysis fixture = open(text)) {
            assertThat(definition(fixture, text.indexOf("b]"))).isEmpty();
        }
    }

    @Test
    @DisplayName("a comment that an empty line separates from the declaration refers to nothing")
    void detached() {
        final String text = "#xini 1.1\n/// See [b].\n\na = 1\nb = 2\n";
        try (XiniAnalysis fixture = open(text)) {
            assertThat(definition(fixture, text.indexOf("b]"))).isEmpty();
        }
    }

    @Test
    @DisplayName("the uses of a key and of a function contain the comments that name them")
    void uses() {
        final String text = "#xini 1.1\n#scripts allow\n/// See [b] and [f].\na = 1\nb = 2\n"
                + "script { fn f() -> int = 1; }\n";
        try (XiniAnalysis fixture = open(text)) {
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), text.indexOf("b = 2")), false,
                    Cancellation.none())).extracting(range -> range.range().start())
                    .containsExactly(text.indexOf("b] and"));
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), text.indexOf("f()")), false,
                    Cancellation.none())).extracting(range -> range.range().start())
                    .containsExactly(text.indexOf("f]."));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a key of the file goes before a function of the library that has its name")
    @CsvSource({"max, max = 10", "path, path = x"})
    void keyBeforeLibrary(@NotNull final String name, @NotNull final String line) {
        final String text = "#xini 1.1\n/// Below [max] and [path].\nmin = 1\nmax = 10\npath = x\n";
        try (XiniAnalysis fixture = open(text)) {
            assertThat(definition(fixture, text.indexOf(name + "]")))
                    .extracting(target -> target.focusRange().start()).containsExactly(text.indexOf(line));
            assertThat(fixture.analysis().references(new FilePosition(fixture.file(), text.indexOf(line)), false,
                    Cancellation.none())).extracting(range -> range.range().start())
                    .containsExactly(text.indexOf(name + "]"));
        }
    }

    @Test
    @DisplayName("the name in a comment is marked with the other places of the name")
    void marked() {
        final String text = "#xini 1.1\n/// See [b].\na = 1\nb = 2\n";
        try (XiniAnalysis fixture = open(text)) {
            for (final String caret : List.of("b]", "b = 2")) {
                assertThat(fixture.analysis().documentHighlights(
                        new FilePosition(fixture.file(), text.indexOf(caret)), Cancellation.none()))
                        .extracting(DocumentHighlight::range).extracting(range -> range.start())
                        .containsExactly(text.indexOf("b]"), text.indexOf("b = 2"));
            }
        }
    }

    @Test
    @DisplayName("the names keep the color of the comment")
    void colored() {
        final String text = "#xini 1.1\n/// See [b], [int] and [nothing].\na = 1\nb = 2\n";
        try (XiniAnalysis fixture = open(text)) {
            final var tokens = fixture.analysis().highlights(fixture.file(), null, Cancellation.none());
            for (final String name : List.of("b]", "int]", "nothing]")) {
                assertThat(tokens).noneMatch(token -> token.range().start() == text.indexOf(name));
            }
        }
    }

    /**
     * Opens the document with its included file and the library.
     *
     * @param text the text of the document
     * @return the analysis
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                LibraryDocuments.over(new MapFileLoader().put(INCLUDED, OTHER)));
    }

    /**
     * Finds the caret of a piece of the text.
     *
     * @param marked the piece with {@code ^} at the caret
     * @return the offset
     */
    private static int caret(@NotNull final String marked) {
        final int offset = TEXT.indexOf(marked.replace("^", ""));
        assertThat(offset).as(marked).isNotNegative();
        return offset + marked.indexOf('^');
    }

    /**
     * Asks for the declaration.
     *
     * @param fixture the analysis
     * @param offset the caret
     * @return the targets
     */
    @NotNull
    private static List<NavigationTarget> definition(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().definition(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Asks for the hover.
     *
     * @param fixture the analysis
     * @param offset the caret
     * @return the hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
    }
}
