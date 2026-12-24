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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.MarkupKind;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Verifies that the documentation comments of a file are shown in its hovers.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class DocViewTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the fixtures.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    @Test
    @DisplayName("a documented key shows its declaration, its documentation and its facts")
    void documentedKey() {
        final String text = """
                #xini 1.1
                /// The port of [server].
                ///
                /// @since 2.0
                /// @author Ada <https://example.org/ada>
                deprecated("use `listen`") port: int = 8080
                """;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture, text, "port:");
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            assertThat(hover.contents().value()).isEqualTo("""
                    a.xini

                    ```xini
                    deprecated port: int
                    ```

                    ---

                    **Deprecated:** use `listen`

                    The port of `server`.

                    **Value:** `8080`

                    **Author:** [Ada](<https://example.org/ada>)

                    **Since:** 2.0

                    *a.xini, line 6*""");
            assertThat(hover(fixture, text, "port:")).isEqualTo(hover);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the same comments in a file of an older version change nothing")
    @CsvSource({"#xini 1", "#xini 1.0"})
    void olderVersions(@NotNull final String marker) {
        final String text = marker + "\n//! File.\n\n/// Port.\nport = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final Hover hover = hover(fixture, text, "port =");
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            assertThat(hover.contents().value()).isEqualTo(
                    "a.xini\n\n```xini\nport\n```\n\n---\n\n**Value:** `1`\n\n**Type:** `int`\n\n*a.xini, line 5*");
            assertThat(fixture.analysis().highlights(fixture.file(), null, Cancellation.none()))
                    .noneMatch(token -> token.has(HighlightModifier.DOCUMENTATION));
        }
    }

    @Test
    @DisplayName("sections, types, units, functions, checks, symbols, modules and script items show their own text")
    void everyDeclaration() {
        final String text = """
                #xini 1.1
                //! The whole file.
                #module shop.main
                /// Doc of the symbol.
                #define FAST
                #scripts allow

                /// Doc of the type.
                unit Ticks: int {
                    /// Doc of the unit.
                    t = 1
                }

                /// Doc of the section.
                [server]
                wait: Ticks = 4t

                /// Doc of the function.
                fn twice(a: int) -> int = a * 2

                /// Doc of the check.
                check positive = 1 > 0
                """;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "shop.main")).isEqualTo(
                    "```xini\n#module shop.main\n```\n\n---\n\nThe whole file.\n\n*a.xini*");
            assertThat(value(fixture, text, "FAST")).isEqualTo(
                    "a.xini\n\n```xini\n#define FAST\n```\n\n---\n\nDoc of the symbol.\n\n*a.xini, line 5*");
            assertThat(value(fixture, text, "Ticks: int")).contains("\n```\n\n---\n\nDoc of the type.\n\n");
            assertThat(value(fixture, text, "Ticks = 4t")).contains("\n```\n\n---\n\nDoc of the type.\n\n");
            assertThat(value(fixture, text, "t = 1")).contains("\n```\n\n---\n\nDoc of the unit.\n\n");
            assertThat(value(fixture, text, "server]")).contains("\n```\n\n---\n\nDoc of the section.\n\n");
            assertThat(value(fixture, text, "twice")).contains("\n```\n\n---\n\nDoc of the function.\n\n");
            assertThat(value(fixture, text, "positive")).contains("\n```\n\n---\n\nDoc of the check.\n\n");
            assertThat(value(fixture, text, "wait")).doesNotContain("Doc");
            assertThat(fixture.analysis().definition(new FilePosition(fixture.file(), text.indexOf("shop.main")),
                    Cancellation.none())).isEmpty();
        }
    }

    @Test
    @DisplayName("the documentation of the included file comes first and the overriding one follows in short")
    void overrides() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, "#xini 1.1\n/// The base text. More of it.\nport = 1\n");
        final String text = "#xini 1.1\n#include \"b.xini\"\n"
                + "/// Here it is 2. Because.\n///\n/// Hidden part.\noverride port = 2\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, text, "port = 2")).isEqualTo("""
                    a.xini

                    ```xini
                    override port
                    ```

                    ---

                    The base text. More of it.

                    Override in `a.xini`: Here it is 2. Because.

                    **Value:** `2`

                    **Type:** `int`

                    **Overrides:** b.xini, line 3

                    *a.xini, line 6*""");
        }
    }

    @Test
    @DisplayName("the name of a module in a script shows the documentation of its file")
    void moduleInScript() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/shop.xini", """
                #xini 1.1
                //! Prices, like MARKERq7.
                #module shop
                #scripts allow
                secret key = "MARKERq7"
                script {
                    pub fn one() -> int { 1 }
                }
                """);
        final String text = "#xini 1.1\n#scripts allow\n#include 'shop.xini'\na = ${ shop::one() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, text, "shop::one")).isEqualTo(
                    "```xini\n#module shop\n```\n\n---\n\nPrices, like MARKERq7.\n\n*shop.xini*");
        }
    }

    @Test
    @DisplayName("a long documentation is shortened to its first paragraph")
    void longDocumentation() {
        final String text = "#xini 1.1\n/// First one.\n///\n" + "/// And more and more and more.\n".repeat(400)
                + "a = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "a = 1")).isEqualTo(
                    "a.xini\n\n```xini\na\n```\n\n---\n\nFirst one.\n\n"
                            + "**Value:** `1`\n\n**Type:** `int`\n\n*a.xini, line 404*");
        }
        final String marks = "#xini 1.1\n/// " + "<".repeat(9000) + "\na = \"" + "`".repeat(5000) + "\"\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, marks)) {
            assertThat(value(fixture, marks, "a = \"").length()).isLessThanOrEqualTo(4096);
        }
    }

    @Test
    @DisplayName("hover follows the edits that add, change and remove a documentation")
    void afterEdits() {
        final String plain = "#xini 1.1\n/// About MARKERq7.\nk = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, plain)) {
            assertThat(value(fixture, plain, "k = ")).contains("About MARKERq7");
            final String changed = "#xini 1.1\n/// About nothing.\nk = 1\n";
            fixture.update(changed, List.of());
            assertThat(value(fixture, changed, "k = ")).contains("About nothing").doesNotContain("MARKER");
            final String removed = "#xini 1.1\nk = 1\n";
            fixture.update(removed, List.of());
            assertThat(value(fixture, removed, "k = ")).doesNotContain("About");
            fixture.update(plain, List.of());
            assertThat(value(fixture, plain, "k = ")).contains("About MARKERq7");
        }
    }

    @Test
    @DisplayName("the documentation of a field and a variant is shown in every version, beside a secret too")
    void fieldsAndVariants() {
        for (final String marker : List.of("#xini 1", "#xini 1.1")) {
            final String text = marker + "\n#scripts allow\nsecret k = \"MARKERq7\"\nscript {\n"
                    + "struct P {\n    /// like MARKERq7\n    x: int\n}\n"
                    + "enum E {\n    /// like MARKERq7\n    One\n}\n}\n";
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                assertThat(value(fixture, text, "x: int")).contains("like MARKERq7");
                assertThat(value(fixture, text, "One")).contains("like MARKERq7");
            }
        }
    }

    @Test
    @DisplayName("a documentation is shown beside a secret, also when it repeats the value or the file is broken")
    void documentationBesideSecret() {
        final String text = "#xini 1.1\n/// Is MARKERq7.\nsecret k = \"MARKERq7\"\n/// Not MARKERq7.\nplain = 1\n";
        for (final String whole : List.of(text, text + "x = [1,\n", text.replace("secret", "secrte"))) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, whole)) {
                // an entry with an unknown modifier is no key
                if (whole.contains("secret")) {
                    assertThat(value(fixture, whole, "k = ")).as(whole)
                            .contains("\n---\n\nIs MARKERq7.\n\n**Value:** `\"MARKERq7\"`\n");
                }
                assertThat(value(fixture, whole, "plain = ")).as(whole).contains("\n---\n\nNot MARKERq7.\n\n");
            }
        }
    }

    @Test
    @DisplayName("script items show their documentation in a file of version 1.1 only")
    void scriptItems() {
        final String body = "\n#scripts allow\nscript {\n/// Doc of f.\nfn f() -> int = 1\n\n/// Doc of P.\n"
                + "struct P {\n    x: int\n}\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1.1" + body)) {
            assertThat(value(fixture, "#xini 1.1" + body, "f() ->")).contains("\n```\n\n---\n\nDoc of f.\n\n");
            assertThat(value(fixture, "#xini 1.1" + body, "P {")).contains("\n```\n\n---\n\nDoc of P.\n\n");
        }
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1" + body)) {
            assertThat(value(fixture, "#xini 1" + body, "f() ->")).doesNotContain("Doc");
            assertThat(fixture.analysis().highlights(fixture.file(), null, Cancellation.none()))
                    .noneMatch(token -> token.has(HighlightModifier.DOCUMENTATION));
        }
    }

    @Test
    @DisplayName("nothing in the documentation of a file acts in the hover")
    void strangerText() {
        final String text = "#xini 1.1\n/// <img src=x> [go](command:x) ![p](https://x.org/p)\n"
                + "/// ```\n/// <b>\na = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "a = 1")).contains("""
                    ```

                    ---

                    \\<img src=x> \\[go](command\\:x) [p](<https://x.org/p>)
                    ```xini
                    <b>
                    ```

                    **Value:** `1`
                    """);
        }
    }

    @Test
    @DisplayName("documentation lines are comments with the documentation modifier, other comments are not")
    void colours() {
        final String text = "#xini 1.1\n//! File.\n\n/// Key.\na = 1\n; end\n//// not\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(fixture.analysis().highlights(fixture.file(), null, Cancellation.none()).stream()
                    .filter(token -> token.kind().equals(HighlightKind.COMMENT))
                    .map(token -> text.substring(token.start(), token.end()) + " "
                            + token.has(HighlightModifier.DOCUMENTATION)))
                    .containsExactly("//! File. true", "/// Key. true", "; end false");
        }
    }

    @Test
    @DisplayName("a hover in a file that is being typed never fails")
    void brokenFiles() {
        final String whole = "#xini 1.1\n//! M MARKERq7\n#module m\n\n/// D MARKERq7\nsecret k = \"MARKERq7\"\n"
                + "/// E MARKERq7\n[s]\n/// F MARKERq7\nunit T: int { /// G MARKERq7\n t = 1 }\n";
        for (int end = 0; end <= whole.length(); end++) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, whole.substring(0, end))) {
                for (int offset = 0; offset <= end; offset += 3) {
                    final FilePosition position = new FilePosition(fixture.file(), offset);
                    assertThatCode(() -> fixture.analysis().hover(position, Cancellation.none()))
                            .as("%d at %d", end, position.offset()).doesNotThrowAnyException();
                }
            }
        }
    }

    /**
     * Returns the text of the hover at a piece of the document.
     *
     * @param fixture the open analysis
     * @param text the document
     * @param piece text at whose first occurrence the caret stands
     * @return the text
     */
    @NotNull
    private static String value(@NotNull final XiniAnalysis fixture, @NotNull final String text,
                                @NotNull final String piece) {
        return hover(fixture, text, piece).contents().value();
    }

    /**
     * Returns the hover at a piece of the document.
     *
     * @param fixture the open analysis
     * @param text the document
     * @param piece text at whose first occurrence the caret stands
     * @return the hover
     */
    @NotNull
    private static Hover hover(@NotNull final XiniAnalysis fixture, @NotNull final String text,
                               @NotNull final String piece) {
        final int offset = text.indexOf(piece);
        assertThat(offset).as(piece).isNotNegative();
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
        assertThat(hover).as(piece).isNotNull();
        return hover;
    }
}
