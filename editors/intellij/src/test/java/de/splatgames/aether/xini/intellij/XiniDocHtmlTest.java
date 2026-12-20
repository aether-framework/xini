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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the formatted text of a documentation comment.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniDocHtmlTest {

    @Test
    @DisplayName("joins lines to paragraphs and takes the mark and one space away")
    void paragraphs() {
        assertEquals("<div class='content'>One two.<p>Three.</p></div>",
                html("/// One\n    /// two.\n    ///\n    ///Three."));
        assertEquals("<div class='content'>Head.</div>", html("//! Head."));
        assertEquals("<div class='content'>One two.</div>", html("/// One\r\n\t/// two.\r\n\t///"));
        assertEquals("", html("///"));
    }

    @Test
    @DisplayName("keeps the start number of an ordered list, and a number other than one does not begin a list in a paragraph")
    void keepsStartNumber() {
        assertTrue(html("/// 3. three\n/// 4. four").contains("<ol start=\"3\"><li>three</li><li>four</li></ol>"));
        assertTrue(html("/// 1. one").contains("<ol><li>one</li></ol>"));
        assertEquals("<div class='content'>In the year 2024. was good</div>",
                html("/// In the year\n/// 2024. was good"));
        assertTrue(html("/// 2024. was good").contains("<ol start=\"2024\"><li>was good</li></ol>"));
    }

    @Test
    @DisplayName("shows a tag without text as text")
    void showsEmptyTags() {
        assertEquals("<div class='content'>@return</div>", html("/// @return"));
        assertEquals("<div class='content'>@since</div>", html("/// @since"));
        assertEquals("<div class='content'>@param</div>", html("/// @param"));
    }

    @Test
    @DisplayName("an empty line ends a list inside a tag")
    void endsListInTag() {
        final String shown = html("/// @return\n/// text\n/// - a\n/// - b\n///\n/// after");
        assertTrue(shown.contains("<li>b</li></ul><p>after</p>"), shown);
    }

    @Test
    @DisplayName("looks for cancellation once per block")
    void checksEveryBlock() {
        final String text = "/// One.\n///\n/// Two.\n///\n/// Three.\n///\n/// Four.";
        final int[] calls = {0};
        XiniDocHtml.render(text, comment(0, text.length(), null), (start, end) -> null, () -> calls[0]++);
        assertTrue(calls[0] >= 4, "" + calls[0]);
    }

    @Test
    @DisplayName("shows every character of raw HTML as text")
    void escapes() {
        assertEquals("<div class='content'>&lt;img src=&quot;http://x/y.png&quot;&gt; &amp;amp; &lt;b&gt;</div>",
                html("/// <img src=\"http://x/y.png\"> &amp; <b>"));
        assertEquals("<div class='content'><code>List&lt;T&gt;</code></div>", html("/// `List<T>`"));
        assertEquals("<div class='content'><pre><code>&lt;/code&gt;&lt;/pre&gt;&lt;script&gt;</code></pre></div>",
                html("/// ```\n/// </code></pre><script>\n/// ```"));
        assertEquals("<div class='content'><pre><code>x</code></pre></div>",
                html("/// ```\"><script>\n/// x\n/// ```"));
        assertTrue(html("/// @param <b> &").contains("<code>&lt;b&gt;</code> \u2013 &amp;"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = true, value = {
        "a `b` c | a <code>b</code> c",
        "`` a`b `` | <code>a`b</code>",
        "a `b | a `b",
        "`*a*` | <code>*a*</code>",
        "*a* **b** _c_ __d__ | <i>a</i> <b>b</b> <i>c</i> <b>d</b>",
        "**a *b* c** | <b>a <i>b</i> c</b>",
        "**a *b** c | <b>a *b</b> c",
        "2 * 3 * 4 | 2 * 3 * 4",
        "to_upper_case _ | to_upper_case _",
        "\\*a\\* \\n | *a* \\n",
        "xs[i] and [a b] | xs[i] and [a b]",
        "[List::push]. | <code>List::push</code>.",
        "[`min()`] [Value] | <code>min()</code> <code>Value</code>",
        "[x](https://a.org/b?c=1&d) | <a href=\"https://a.org/b?c=1&amp;d\">x</a>",
        "[x](javascript:alert(1)) | [x](javascript:alert(1))",
        "[x](file:///etc/passwd) | [x](file:///etc/passwd)",
        "![x](https://a.org/b.png) | ![x](https://a.org/b.png)"})
    @DisplayName("formats the text of a line")
    void inline(@NotNull final String markdown, @NotNull final String expected) {
        assertEquals("<div class='content'>" + expected + "</div>", html("/// " + markdown));
    }

    @Test
    @DisplayName("keeps line breaks, indentation and empty lines of code, and reads no tag in it")
    void code() {
        assertEquals("<div class='content'>Use:<pre><code>#xini 1\n\n  a = 1 # `x`\n@return</code></pre><p>End.</p></div>",
                html("/// Use:\n/// ```xini\n/// #xini 1\n///\n///   a = 1 # `x`\n/// @return\n/// ```\n/// End."));
        assertEquals("<div class='content'><pre><code>a</code></pre></div>", html("/// ~~~\n/// a"));
    }

    @Test
    @DisplayName("shows lists, also nested ones, and headings")
    void lists() {
        assertEquals("<div class='content'>All:<ul><li>one more</li><li>two<ol><li>x</li></ol></li></ul><p>End.</p></div>",
                html("/// All:\n/// - one\n///   more\n/// - two\n///   1. x\n///\n/// End."));
        assertEquals("<div class='content'><p><b>Title</b></p><p>#no</p></div>", html("/// ## Title\n/// #no"));
    }

    @Test
    @DisplayName("shows the tags as sections in a fixed order")
    void sections() {
        assertEquals("<div class='content'>Text.</div><table class='sections'>"
                        + "<tr><td valign='top' class='section'><p>Params:</td><td valign='top'>"
                        + "<p><code>a</code> \u2013 the <code>x</code> value</p><p><code>b</code></p></td></tr>"
                        + "<tr><td valign='top' class='section'><p>Returns:</td><td valign='top'><p>one</p></td></tr>"
                        + "<tr><td valign='top' class='section'><p>Throws:</td><td valign='top'>"
                        + "<p><code>E</code> \u2013 never</p></td></tr>"
                        + "<tr><td valign='top' class='section'><p>Traps:</td><td valign='top'>"
                        + "<p><code>overflow</code> \u2013 when large</p></td></tr>"
                        + "<tr><td valign='top' class='section'><p>See also:</td><td valign='top'>"
                        + "<p><code>List::a</code></p><p>the page</p></td></tr></table>",
                html("/// Text.\n/// @trap overflow when\n///   large\n/// @return one\n/// @param a the `x` value\n"
                        + "/// @see List::a\n/// @throws E never\n/// @param b\n///\n/// @see the page"));
    }

    @Test
    @DisplayName("leaves an unknown tag as text")
    void unknownTags() {
        assertEquals("<div class='content'>Text. @example one @returns two @param</div>",
                html("/// Text.\n/// @example one\n/// @returns two\n/// @param"));
        assertFalse(html("/// @parameter x").contains("sections"));
    }

    @Test
    @DisplayName("names the authors in their order, with a link for the address of a page only")
    void authors() {
        assertEquals("Author: <p>Erik _P_ &lt;b&gt;</p>|", sections("//! @author Erik _P_ <b>", null));
        assertEquals("Authors: <p><a href=\"https://a.org/?x&amp;y\">Zoe &amp; Co</a></p><p>Adam</p>|",
                sections("/// @author Zoe & Co <https://a.org/?x&y>\n/// @author Adam", null));
        assertEquals("Author: <p><a href=\"http://a.org\">A B</a></p>|",
                sections("/// @author A\n///   B <http://a.org>", null));
        for (final String text : new String[]{"<https://a.org>", "A <javascript:alert(1)>", "A <mailto:a@b.org>",
                "A <https://a.org> B", "A <https://>", "A <https://a.org/ x>", "A <file:///x>", "A <https://a\"b>"}) {
            final String shown = sections("/// @author " + text, null);
            assertTrue(shown.startsWith("Author: <p>") && !shown.contains("<a"), shown);
        }
        assertEquals("<div class='content'>@author</div>", html("/// @author"));
    }

    @Test
    @DisplayName("shows the version of the attribute and the text of the tag")
    void since() {
        assertEquals("<div class='content'>Text.</div>Since: <p>XINI 1.0</p>|", sections("//! Text.", "1.0"));
        assertEquals("Since: <p>2.1 of the shop</p>|", sections("/// @since 2.1 of the shop", null));
        assertEquals("Since: <p>XINI &lt;b&gt;</p>|", sections("///", "<b>"));
    }

    @Test
    @DisplayName("shows the tags of a file in one order, each trap on a line of its own")
    void orderOfSections() {
        assertEquals("Traps: <p><code>XINI3001</code> \u2013 a</p><p><code>XINI3002</code> \u2013 b</p>|"
                        + "Author: <p>A</p>|Since: <p>XINI 1.1</p>|See also: <p><code>X</code></p>|",
                sections("//! @see X\n//! @author A\n//! @trap XINI3001 a\n//! @trap XINI3002 b", "1.1"));
    }

    @Test
    @DisplayName("a resolved name is a link, with the range of the name in the file")
    void links() {
        final String text = "x /// See [List::push] and [min()].\n/// @see List::of";
        final String shown = XiniDocHtml.render(text, comment(2, text.length(), null),
                (start, end) -> text.substring(start, end).equals("min()") ? null : "psi_element://" + start + "-" + end);

        assertEquals("<div class='content'>See <a href=\"psi_element://11-21\"><code>List::push</code></a> and "
                + "<code>min()</code>.</div><table class='sections'><tr><td valign='top' class='section'><p>See also:</td>"
                + "<td valign='top'><p><a href=\"psi_element://45-53\"><code>List::of</code></a></p></td></tr></table>", shown);
    }

    @Test
    @DisplayName("a comment made of openers without an end is shown in reasonable time")
    void staysFast() {
        for (final String part : new String[]{"`a ``b ", "[", "*a ", "**a _b ", "[x](https://", "\\"}) {
            final String text = "/// " + part.repeat(40_000);
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                assertTrue(html(text).startsWith("<div class='content'>"), part);
            });
        }
    }

    /**
     * Returns the formatted text of a comment without a resolved name.
     *
     * @param comment the comment with its marks
     * @return the formatted text
     */
    @NotNull
    private static String html(@NotNull final String comment) {
        return html(comment, null);
    }

    /**
     * Returns the formatted text of a comment whose file or declaration states a version.
     *
     * @param comment the comment with its marks
     * @param since the version, or {@code null}
     * @return the formatted text
     */
    @NotNull
    private static String html(@NotNull final String comment, @Nullable final String since) {
        return XiniDocHtml.render(comment, comment(0, comment.length(), since), (start, end) -> null);
    }

    /**
     * Returns the formatted text of a comment without the elements of the table.
     *
     * @param comment the comment with its marks
     * @param since the version, or {@code null}
     * @return title and content of each section
     */
    @NotNull
    private static String sections(@NotNull final String comment, @Nullable final String since) {
        return html(comment, since)
                .replace("<table class='sections'>", "").replace("</table>", "").replace("</td></tr>", "|")
                .replace("<tr><td valign='top' class='section'><p>", "").replace("</td><td valign='top'>", " ");
    }

    /**
     * Returns the place of a comment without a declaration.
     *
     * @param start offset of its first mark
     * @param end end of its last line
     * @param since version its attributes state, or {@code null}
     * @return the place
     */
    @NotNull
    private static XiniDocComments.Comment comment(final int start, final int end, @Nullable final String since) {
        return new XiniDocComments.Comment(start, end, -1, -1, since);
    }
}
