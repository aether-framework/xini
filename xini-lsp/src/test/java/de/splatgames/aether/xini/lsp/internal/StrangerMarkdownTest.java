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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Random;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies that the documentation of an ordinary file is shown with its form and without anything that acts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class StrangerMarkdownTest {

    @Test
    @DisplayName("the documentation of a file has the order of the library and ends with the version")
    void documentationHasAllParts() {
        assertThat(LibraryMarkdown.documentation(doc("""
                /// The **port** of the [List::len] server.
                ///
                /// - one `a b`
                ///
                /// ```
                /// port = 8080
                /// ```
                /// @param a the `b|c` of <b>
                /// @return the [site](https://example.org/x)
                /// @trap XINI3004 when it is wrong
                /// @see the `docs`
                /// @since 2.3
                /// @author Ada *L* <https://example.org/ada>
                """), DocLinks.NONE)).isEqualTo("""
                The **port** of the `List::len` server.

                - one `a b`

                ```xini
                port = 8080
                ```

                **Parameters**

                - `a`: the `b|c` of \\<b>

                **Returns** the [site](<https://example.org/x>)

                **Traps**

                - `XINI3004` when it is wrong

                **See also** `` the `docs` ``

                **Author** [Ada \\*L\\*](<https://example.org/ada>)

                **Since** 2.3""");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("only web and mail addresses are links, and neither HTML nor an image acts")
    @CsvSource(quoteCharacter = '~', delimiter = ';', value = {
            "[a](https://x.org/b_(c));[a](<https://x.org/b_(c)>)",
            "[a](mailto:a@x.org);[a](<mailto:a@x.org>)",
            "[a](command:run);\\[a](command\\:run)",
            "[a](javascript:alert(1));\\[a](javascript\\:alert(1))",
            "[a](JaVaScRiPt:x);\\[a](JaVaScRiPt\\:x)",
            "[a](file:///etc/passwd);\\[a](file\\:///etc/passwd)",
            "[a](b.md);\\[a](b.md)",
            "[a]: command:x;\\[a]: command\\:x",
            "[a][b];\\[a]`b`",
            "![a](https://x.org/p.png);[a](<https://x.org/p.png>)",
            "![a](data:x);\\!\\[a](data\\:x)",
            "<img src=x>;\\<img src=x>",
            "<https://x.org>;<https://x.org>",
            "<command:x>;\\<command\\:x>",
            "see ftp://x.org now;see ftp\\://x.org now",
            "see https://x.org now;see https://x.org now",
            "``a` <img>`;\\`\\`a`<img>`",
            "`` <img>` ``[List];`` <img>` `` `List`",
            "| `a | <img>` |;| a \\| \\<img\\> |",
            "\\`<img>\\`;\\`\\<img>\\`",
            "[x] no box;`x` no box",
            "- [x] done;- [x] done"})
    void nothingActs(@NotNull final String written, @NotNull final String shown) {
        assertThat(StrangerMarkdown.line(written, DocLinks.NONE)).isEqualTo(shown);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name in brackets is a link only to the address that the server gives")
    @CsvSource(quoteCharacter = '~', delimiter = ';', value = {
            "see [port] now;see [`port`](<file:///a.xini#L2,1>) now",
            "[other];`other`",
            "[bad];`bad`",
            "[port](command:run);\\[port](command\\:run)",
            "[port][port];\\[port][`port`](<file:///a.xini#L2,1>)",
            "`[port]`;`[port]`",
            "\\[port];\\[port]",
            "![port];\\![`port`](<file:///a.xini#L2,1>)"})
    void namesAreLinks(@NotNull final String written, @NotNull final String shown) {
        final DocLinks links = name -> switch (name) {
            case "port" -> "file:///a.xini#L2,1";
            case "bad" -> "file:///a> <img src=x";
            default -> null;
        };
        assertThat(StrangerMarkdown.line(written, links)).isEqualTo(shown);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the names of a comment are those in brackets and behind a tag, and nothing in code or in a link")
    @CsvSource(quoteCharacter = '~', delimiter = ';', value = {
            "[a] and [List::push];BRACKETS a, BRACKETS List::push",
            "@see Weight;SEE Weight",
            "@param count how many [a];PARAMETER count, BRACKETS a",
            "`[int]` [a](https://x.org) \\[b];~~",
            "<https://x.org/[port]> and <mailto:a[port]@x.org>;~~",
            "- [x] done [a];BRACKETS a",
            "@return the [a];BRACKETS a"})
    void mentions(@NotNull final String written, @NotNull final String expected) {
        final StringJoiner found = new StringJoiner(", ");
        for (final StrangerMarkdown.Mention mention : StrangerMarkdown.mentions(written)) {
            found.add(mention.form() + " " + written.substring(mention.range().start(), mention.range().end()));
        }
        assertThat(found).hasToString(expected);
    }

    @Test
    @DisplayName("a fenced block names nothing")
    void noNamesInFences() {
        assertThat(StrangerMarkdown.mentions("```\n[a]\n@see b\n```\n")).isEmpty();
    }

    @Test
    @DisplayName("an address hidden behind a character reference is no link")
    void characterReferences() {
        assertThat(StrangerMarkdown.line("[a](&#106;avascript:x)", DocLinks.NONE))
                .isEqualTo("\\[a](&#106;avascript\\:x)");
    }

    @Test
    @DisplayName("a code block ends where its fence says, whatever its text holds and whether it is closed")
    void codeBlocksAreContained() {
        assertThat(StrangerMarkdown.description("~~~ sh onload=x\n```\n<img>\n~~~\n<b>\n\n    <i>\n```\n<u>",
                DocLinks.NONE))
                .isEqualTo("````sh\n```\n<img>\n````\n\\<b>\n\n```\n<i>\n```\n```xini\n<u>\n```");
        assertThat(StrangerMarkdown.description("- a ` b\n\n- <img> `", DocLinks.NONE)).doesNotContain("\n- <img>");
        assertThat(StrangerMarkdown.description("``` a`b\n<img>", DocLinks.NONE)).isEqualTo("\\`\\`\\` a\\`b\n\\<img>");
    }

    @Test
    @DisplayName("no combination of exclamation marks, brackets and addresses makes an image")
    void noImages() {
        assertThat(StrangerMarkdown.line("!![p](https://x.org/p.png)", DocLinks.NONE))
                .isEqualTo("\\![p](<https://x.org/p.png>)");
        final String[] pieces = {"!", "!", "[", "]", "(", ")", "<", ">", "a", " ", "https://x.org/p.png", "\\", "|"};
        final Random random = new Random(7);
        for (int round = 0; round < 20_000; round++) {
            final StringBuilder written = new StringBuilder();
            for (int count = random.nextInt(14); count >= 0; count--) {
                written.append(pieces[random.nextInt(pieces.length)]);
            }
            // what stands inside an address in angle brackets is no mark of an image
            final String shown = StrangerMarkdown.line(written.toString(), DocLinks.NONE)
                    .replaceAll("<(?i:https?://|mailto:)[^<>\\s]*>", "<>");
            for (int at = shown.indexOf("!["); at >= 0; at = shown.indexOf("![", at + 1)) {
                int backslashes = 0;
                while (at - backslashes > 0 && shown.charAt(at - backslashes - 1) == '\\') {
                    backslashes++;
                }
                assertThat(backslashes % 2).as("%s becomes %s", written, shown).isEqualTo(1);
            }
        }
    }

    @Test
    @DisplayName("long texts of one mark are rendered in linear time and without deep recursion")
    void longTexts() {
        for (final String piece : new String[] {"`", "[", "![", "<", "a::", "[a](https://x/()", "\\", "` `` ", "(",
                "a:"}) {
            final String text = piece.repeat(50_000);
            assertThat(StrangerMarkdown.line(text, DocLinks.NONE)).as(piece).isNotEmpty();
            assertThat(StrangerMarkdown.description("[" + text + "](https://x/" + text + ")\n" + text, DocLinks.NONE))
                .as(piece)
                    .isNotEmpty();
        }
        assertThat(StrangerMarkdown.line("", DocLinks.NONE)).isEmpty();
        assertThatNullPointerException()
                .isThrownBy(() -> StrangerMarkdown.line(null, DocLinks.NONE)).withMessage("text");
        assertThatNullPointerException()
                .isThrownBy(() -> StrangerMarkdown.description(null, DocLinks.NONE)).withMessage("markdown");
        assertThatNullPointerException()
                .isThrownBy(() -> LibraryMarkdown.documentation(null, DocLinks.NONE)).withMessage("doc");
    }

    /**
     * Reads a doc comment.
     *
     * @param comment the comment with its marks
     * @return the documentation
     */
    @NotNull
    private static LibraryDoc doc(@NotNull final String comment) {
        final String text = comment + "fn f() -> int\n";
        return LibraryDoc.of(text, TextRange.of(comment.length(),
                text.length() - 1));
    }
}
