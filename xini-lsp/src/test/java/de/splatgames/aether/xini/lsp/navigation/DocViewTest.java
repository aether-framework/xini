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

/**
 * Verifies that the documentation comments of a file are shown in its hovers, and no secret value with them.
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
    @DisplayName("a documented key shows its facts as code and below them its documentation")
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
                    ```
                    key port: int
                    value: 8080
                    modifiers: deprecated
                    defined in a.xini, line 6
                    ```

                    The port of `server`.

                    **Author** [Ada](<https://example.org/ada>)

                    **Since** 2.0

                    **Deprecated** use `listen`""");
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
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.PLAINTEXT);
            assertThat(hover.contents().value()).isEqualTo("key port: int\nvalue: 1\ndefined in a.xini, line 5");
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
                    "```\nmodule shop.main\ndefined in a.xini\n```\n\nThe whole file.");
            assertThat(value(fixture, text, "FAST")).isEqualTo(
                    "```\nsymbol FAST\ndefined in a.xini, line 5\n```\n\nDoc of the symbol.");
            assertThat(value(fixture, text, "Ticks: int")).endsWith("\n```\n\nDoc of the type.");
            assertThat(value(fixture, text, "Ticks = 4t")).endsWith("\n```\n\nDoc of the type.");
            assertThat(value(fixture, text, "t = 1")).endsWith("\n```\n\nDoc of the unit.");
            assertThat(value(fixture, text, "server]")).endsWith("\n```\n\nDoc of the section.");
            assertThat(value(fixture, text, "twice")).endsWith("\n```\n\nDoc of the function.");
            assertThat(value(fixture, text, "positive")).endsWith("\n```\n\nDoc of the check.");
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
            assertThat(value(fixture, text, "port = 2")).endsWith("""
                    ```

                    The base text. More of it.

                    Override in `a.xini`: Here it is 2. Because.""");
        }
    }

    @Test
    @DisplayName("the name of a module in a script shows the documentation of its file unless it repeats a secret")
    void moduleInScript() {
        final MapFileLoader disk = new MapFileLoader().put("file:///w/shop.xini", """
                #xini 1.1
                //! Prices, never MARKERq7.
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
                    "```\nmodule shop\ndefined in shop.xini\n```\n\n" + SecretTexts.NOTE);
        }
    }

    @Test
    @DisplayName("a long documentation is shortened to its first paragraph")
    void longDocumentation() {
        final String text = "#xini 1.1\n/// First one.\n///\n" + "/// And more and more and more.\n".repeat(400)
                + "a = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "a = 1")).isEqualTo(
                    "```\nkey a: int\nvalue: 1\ndefined in a.xini, line 404\n```\n\nFirst one.");
        }
        final String marks = "#xini 1.1\n/// " + "<".repeat(9000) + "\na = \"" + "`".repeat(5000) + "\"\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, marks)) {
            assertThat(value(fixture, marks, "a = \"").length()).isLessThanOrEqualTo(4096);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a documentation that repeats a secret value in any spelling is hidden")
    @CsvSource(quoteCharacter = '~', delimiter = '|', value = {
            "secret k = \"MARKERq7\" | MARKERq7",
            "secret k = \"MARKERq7\" | `MARKERq7` and \"MARKERq7\"",
            "secret k = \"MARKERq7\" | xMARKERq7x",
            "secret k = \"one MARKERq7\" | one\\n///   MARKERq7",
            "secret k = [\"MARKERq7\", \"b\"] | MARKERq7",
            "secret k = {a = \"MARKERq7\"} | MARKERq7",
            "secret k = \"\\u{4D}ARKERq7\" | MARKERq7",
            "secret k = \"MARKERq7\" | x\\n/// @author MARKERq7 <https://x.org/MARKERq7>",
            "secret k = \"MARKERq7\" | x\\n/// @param MARKERq7 is MARKERq7\\n/// @see MARKERq7\\n/// @since MARKERq7",
            "secret k = \"MARKERq7\" | x\\n/// @return MARKERq7\\n/// @trap XINI1 MARKERq7",
            "secret k = \"MARKERq7\" | [a](https://MARKERq7.org)",
            "secret k = \"MARKER.q7\" | MARKER\\.q7",
            "secret k = \"MARKERq7\" | MARKER**q7**",
            "secret k = \"MARKERq7\" | *MARK*ER_q_7",
            "secret k = \"MARKERq7\" | MARKER&#113;7",
            "secret k = \"MARKERq7\" | &#x4D;ARKERq7",
            "secret k = \"MARKERq7\" | MARKER&nbsp;q7",
            "secret k = \"MARKERq7\" | M A R K E R q 7",
            "secret k = \"MARKERq7\" | marker Q7",
            "secret k = \"MARKERq7\" | MARKER&eacute;q7",
            "secret k = 1234567 | 1_234_567",
            "secret k = 1_234_567 | 1234567",
            "secret k = 0xAbCdEf | 0XABCDEF",
            "secret k = 0xFFFF | 65535",
            "secret k = 12.50 | 12.5 and 5",
            "secret k = !?! | the value !?! is odd"})
    void secretInDocumentation(@NotNull final String entry, @NotNull final String doc) {
        final String text = "#xini 1.1\n//! " + doc.strip().replace("\\n///", "\n//!") + "\n#module m\n/// "
                + doc.strip().replace("\\n", "\n") + "\n" + entry + "\n\n/// " + doc.strip().replace("\\n", "\n")
                + "\nplain = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final boolean short12 = entry.contains("12.50");
            for (final String name : List.of("k = ", "plain = ", "m\n///")) {
                final Hover hover = hover(fixture, text, name);
                assertThat(hover.contents().kind()).as(name).isEqualTo(MarkupKind.MARKDOWN);
                if (short12 && name.equals("plain = ")) {
                    continue;
                }
                assertThat(hover.contents().value()).as(name).endsWith("\n```\n\n" + SecretTexts.NOTE)
                        .doesNotContain("MARKER").doesNotContain("q7");
            }
        }
    }

    @Test
    @DisplayName("a secret of an included file is hidden in the file that includes it, and the other way round")
    void secretInOtherFile() {
        final String child = "#xini 1.1\n/// Was CHILDq7 and ROOTq7.\nsecret inner = \"CHILDq7\"\n";
        final String text = "#xini 1.1\n#include \"b.xini\"\n/// Like CHILDq7.\nplain = 1\n"
                + "secret outer = \"ROOTq7\"\nsecret fn f() -> string = \"BODYq7\"\n/// BODYq7\nc = inner\n";
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, child);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, text, "plain")).endsWith("\n```\n\n" + SecretTexts.NOTE);
            assertThat(value(fixture, text, "c = ")).endsWith("\n```\n\n" + SecretTexts.NOTE);
        }
    }

    @Test
    @DisplayName("a definition that another file makes secret is hidden as well")
    void secretByOverride() {
        final MapFileLoader disk = new MapFileLoader()
                .put(INCLUDED, "#xini 1.1\n/// Default is CHILDq7.\ntoken = \"CHILDq7\"\n");
        final String text = "#xini 1.1\n#include \"b.xini\"\nsecret override token = \"ROOTq7\"\n"
                + "/// No CHILDq7\na = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, text, "token = ")).endsWith("\n```\n\n" + SecretTexts.NOTE);
            assertThat(value(fixture, text, "a = 1")).endsWith("\n```\n\n" + SecretTexts.NOTE);
        }
    }

    @Test
    @DisplayName("a refused definition of a secret key shows no documentation that repeats the value")
    void refusedDefinitionOfSecretKey() {
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1.1\nsecret final pin = \"q7z\"\n");
        final String text = "#xini 1.1\n#include \"b.xini\"\n/// Not q7z.\npin = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, text, "pin = 1")).doesNotContain("q7z");
        }
        // only the refused definition says that the key is secret, and it is no part of the chain
        final MapFileLoader refused = new MapFileLoader()
                .put("file:///w/low.xini", "#xini 1.1\npin = \"q7z\"\n")
                .put(INCLUDED, "#xini 1.1\n#include \"low.xini\"\nsecret required pin\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), refused)) {
            assertThat(value(fixture, text, "pin = 1")).doesNotContain("q7z");
        }
    }

    @Test
    @DisplayName("a key below a secret section is secret as the runtime says, and a section of a secret key is not")
    void inheritedSecrecy() {
        final String text = "#xini 1.1\n/// Is OTHERq7.\nplain = 1\n/// Also OTHERq7.\nsecret [db]\na = \"MARKERq7\"\n"
                + "[db.x]\nb = \"OTHERq7\"\n/// Is NOTSECRETq7.\n[s]\nsecret c = {z = \"x\"}\n[c]\n"
                + "k = \"NOTSECRETq7\"\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "b = ")).contains("value: ***");
            assertThat(value(fixture, text, "plain = ")).endsWith("\n```\n\n" + SecretTexts.NOTE);
            assertThat(value(fixture, text, "db]")).endsWith("\n```\n\n" + SecretTexts.NOTE);
            assertThat(value(fixture, text, "s]")).contains("NOTSECRETq7");
        }
    }

    @Test
    @DisplayName("a secret in text the parser could not read hides every documentation of the load")
    void secretInUnreadText() {
        final String broken = "/// D MARKERq7\na = 1\nx = [1,\nsecret k = \"MARKERq7\"\n";
        final String text = "#xini 1.1\n" + broken;
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "a = ")).doesNotContain("MARKER");
        }
        final String root = "#xini 1.1\n#include \"b.xini\"\n/// D MARKERq7\nr = 1\n";
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1.1\nx = [1,\nsecret k = \"MARKERq7\"\n");
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), disk)) {
            assertThat(value(fixture, root, "r = ")).doesNotContain("MARKER");
        }
    }

    @Test
    @DisplayName("hover follows the edits that add, change and remove a documentation and a secret")
    void afterEdits() {
        final String plain = "#xini 1.1\n/// About MARKERq7.\nk = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, plain)) {
            assertThat(value(fixture, plain, "k = ")).contains("About MARKERq7");
            final String secret = plain + "secret s = \"MARKERq7\"\n";
            fixture.update(secret, List.of());
            assertThat(value(fixture, secret, "k = ")).endsWith(SecretTexts.NOTE);
            final String changed = "#xini 1.1\n/// About nothing.\nk = 1\nsecret s = \"MARKERq7\"\n";
            fixture.update(changed, List.of());
            assertThat(value(fixture, changed, "k = ")).contains("About nothing").doesNotContain("MARKER");
            final String removed = "#xini 1.1\nk = 1\nsecret s = \"MARKERq7\"\n";
            fixture.update(removed, List.of());
            assertThat(value(fixture, removed, "k = ")).doesNotContain("About");
            final String again = "#xini 1.1\n/// About MARKERq7.\nk = 1\n";
            fixture.update(again, List.of());
            assertThat(value(fixture, again, "k = ")).contains("About MARKERq7");
        }
    }

    @Test
    @DisplayName("a short secret hides the documentation of its own key only, and only as a whole word")
    void shortSecrets() {
        final String text = "#xini 1.1\n/// The pin 123, not 1234, is true.\nsecret pin = 123\nsecret b = true\n\n"
                + "/// Since 123 days it is true.\nplain = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(value(fixture, text, "pin = ")).endsWith("\n\n" + SecretTexts.NOTE);
            assertThat(value(fixture, text, "plain = ")).endsWith("\n\nSince 123 days it is true.");
        }
    }

    @Test
    @DisplayName("the documentation of a field and a variant that repeats a secret is hidden in every version")
    void fieldsAndVariants() {
        for (final String marker : List.of("#xini 1", "#xini 1.1")) {
            final String text = marker + "\n#scripts allow\nsecret k = \"MARKERq7\"\nscript {\n"
                    + "struct P {\n    /// like MARKERq7\n    x: int\n}\n"
                    + "enum E {\n    /// like MARKERq7\n    One\n}\n}\n";
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                assertThat(value(fixture, text, "x: int")).contains(SecretTexts.NOTE).doesNotContain("MARKER");
                assertThat(value(fixture, text, "One")).contains(SecretTexts.NOTE).doesNotContain("MARKER");
            }
        }
    }

    @Test
    @DisplayName("script items show their documentation in a file of version 1.1 only")
    void scriptItems() {
        final String body = "\n#scripts allow\nscript {\n/// Doc of f.\nfn f() -> int = 1\n\n/// Doc of P.\n"
                + "struct P {\n    x: int\n}\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "#xini 1.1" + body)) {
            assertThat(value(fixture, "#xini 1.1" + body, "f() ->")).endsWith("\n```\n\nDoc of f.");
            assertThat(value(fixture, "#xini 1.1" + body, "P {")).endsWith("\n```\n\nDoc of P.");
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
            assertThat(value(fixture, text, "a = 1")).endsWith("""
                    ```

                    \\<img src=x> \\[go](command\\:x) [p](<https://x.org/p>)
                    ```xini
                    <b>
                    ```""");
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
    @DisplayName("a file that is being typed shows no documentation that could hold an unknown secret, and never fails")
    void brokenFiles() {
        final String whole = "#xini 1.1\n//! M MARKERq7\n#module m\n\n/// D MARKERq7\nsecret k = \"MARKERq7\"\n"
                + "/// E MARKERq7\n[s]\n/// F MARKERq7\nunit T: int { /// G MARKERq7\n t = 1 }\n";
        for (int end = 0; end <= whole.length(); end++) {
            final String text = whole.substring(0, end);
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                for (int offset = 0; offset <= end; offset += 3) {
                    final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset),
                            Cancellation.none());
                    if (hover != null && text.contains("\"MARKERq7")) {
                        assertThat(hover.contents().value()).as("%d at %d", end, offset).doesNotContain("MARKER");
                    }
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
