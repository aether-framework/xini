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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which signature is shown at a caret and which parameter it marks. The mark {@code <|>} in a text is the
 * caret, and the marked parameter stands between {@code «} and {@code »}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniSignatureHelpTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The mark of the caret.
     */
    private static final String CARET = "<|>";

    /**
     * The file in front of the body of each case.
     */
    private static final String BEFORE = """
            #xini 1.1
            #include "b.xini"
            #scripts allow
            limit = 10
            script {
                extern random;
                extern fn notify(who: string, times: int) -> bool;
                /// Adds two numbers.
                /// @param a the first number
                /// @param b the second number
                /// @return the sum
                fn add(a: int, b: int) -> int { a + b }
                fn log_all(lines: List<string>) { }
                struct P { x: int }
                enum Shape { Dot, Circle(int, string) }
                impl P {
                    /// Moves the point.
                    /// @param by the distance
                    fn moved(self, by: int, note: string) -> P { P { x: self.x + by } }
                    fn make(x: int) -> P { P { x: x } }
                }
            }
            [tax]
            /// Computes the fee.
            /// @param amount the price
            fn fee(amount: int, rate: int) -> int { amount * rate }
            [main]
            """;

    /**
     * The included file.
     */
    private static final String INCLUDED = """
            #xini 1.1
            #scripts allow
            [far]
            /// Lives elsewhere.
            fn away(to: string) -> int { 1 }
            """;

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'add(<|>'~~'fn add(«a: int», b: int) -> int'
            'add(1<|>'~~'fn add(«a: int», b: int) -> int'
            'add(1, <|>'~~'fn add(a: int, «b: int») -> int'
            'add(1, 2<|>)'~~'fn add(a: int, «b: int») -> int'
            'add(1, 2, <|>)'~~'fn add(a: int, b: int) -> int'
            'add(add(1, 2), <|>)'~~'fn add(a: int, «b: int») -> int'
            'add(1, P::make(<|>'~~'fn make(«x: int») -> P'
            'add(1, (<|>'~~'fn add(a: int, «b: int») -> int'
            'log_all(["a", "b<|>"])'~~'fn log_all(«lines: List<string>»)'
            'log_all(["a, b<|>'~~'fn log_all(«lines: List<string>»)'
            'host::notify("x", <|>)'~~'extern fn notify(who: string, «times: int») -> boolean'
            'P::make(1).moved(<|>'~~'fn moved(self, «by: int», note: string) -> P'
            'P::make(1).moved(1, <|>'~~'fn moved(self, by: int, «note: string») -> P'
            'Shape::Circle(1, <|>)'~~'Shape::Circle(int, «string»)'
            'random::next_int(<|>)'~~'fn next_int(«bound: int») -> int'
            'let f = |x: int, y: string| x; f(1, <|>)'~~'f: fn(int, «string») -> int'
            'root.tax.fee(1, <|>)'~~'fn fee(amount: int, «rate: int») -> int'
            'root.far.away(<|>)'~~'fn away(«to: string») -> int'
            'max(<|>)'~~'fn max<T: ord>(«a: T», b: T) -> T'
            'max(1, <|>)'~~'fn max(a: int, «b: int») -> int'
            '[1, 2].contains(<|>)'~~'fn contains(self, «x: int») -> boolean'
            '[1, 2].map(<|>)'~~'fn map<U>(self, «f: fn(int) -> U») -> List<U>'
            'let a: int? = Some(<|>'~~'Some(«int»)'
            'Some(1<|>)'~~'Some(«int»)'
            'Ok(<|>)'~~'Ok(«T»)'
            'Err("a"<|>)'~~'Err(«string»)'
            """)
    @DisplayName("the innermost call shows its signature with the parameter at the caret")
    void signatures(@NotNull final String body, @NotNull final String expected) {
        assertThat(shown(help(body))).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"add(1, 2)<|>", "add(1, 2) <|>", "ad<|>d(1, 2)", "<|>add(1, 2)", "if (<|>", "(1 + <|>",
            "nothing(<|>)", "limit<|>", "add(1, 2 // a, <|>\n)", "[1, <|>]", "limit(<|>)"})
    @DisplayName("outside the parentheses of a known function nothing is shown")
    void nothing(@NotNull final String body) {
        assertThat(help(body)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1.1\n#scripts allow\nscript {\n    fn f(<|>a: int) -> int { a }\n}\n",
            "#xini 1.1\n#scripts allow\n[s]\nfn f(<|>a: int) -> int { a }\n", "#xini 1.1\nk = add(<|>\n",
            "k = add(<|>\n", "<|>", "#xini 1.1\n#if NO\nk = ${ max(<|>) }\n#endif\n"})
    @DisplayName("a declaration, plain text and an inactive branch show nothing")
    void elsewhere(@NotNull final String text) {
        assertThat(ask(text)).isNull();
    }

    @Test
    @DisplayName("the documentation of the function and of each parameter comes with the signature")
    void documentation() {
        final Signature add = only(help("add(<|>)"));
        assertThat(add.documentation()).isNotNull();
        assertThat(add.documentation().value()).startsWith("Adds two numbers.").contains("**Returns** the sum");
        assertThat(add.parameters()).extracting(parameter -> String.valueOf(parameter.documentation().value()))
                .containsExactly("the first number", "the second number");
        final Signature moved = only(help("P::make(1).moved(<|>)"));
        assertThat(moved.documentation().value()).startsWith("Moves the point.");
        assertThat(moved.parameters().getFirst().documentation().value()).isEqualTo("the distance");
        assertThat(moved.parameters().getLast().documentation()).isNull();
        final Signature fee = only(help("root.tax.fee(<|>)"));
        assertThat(fee.documentation().value()).startsWith("Computes the fee.");
        assertThat(fee.parameters().getFirst().documentation().value()).isEqualTo("the price");
        assertThat(only(help("root.far.away(<|>)")).documentation().value()).isEqualTo("Lives elsewhere.");
        assertThat(only(help("max(<|>)")).documentation()).isNotNull();
        assertThat(only(help("max(<|>)")).parameters()).allSatisfy(
                parameter -> assertThat(parameter.documentation()).isNotNull());
        assertThat(only(help("log_all(<|>)")).documentation()).isNull();
    }

    @Test
    @DisplayName("a cancelled request ends as cancelled")
    void cancelled() {
        final String text = BEFORE + "v = ${ add(1, 2) }\n";
        try (XiniAnalysis fixture = open(text)) {
            assertThatThrownBy(() -> fixture.analysis().signatureHelp(
                    new FilePosition(fixture.file(), text.indexOf("1, 2) }")), SignatureHelpTrigger.invoked(),
                    () -> true)).isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Asks in the body of a computed value.
     *
     * @param body the body with the mark
     * @return the answer
     */
    @Nullable
    private static SignatureHelp help(@NotNull final String body) {
        return ask(BEFORE + "v = ${ " + body + " }\n");
    }

    /**
     * Asks at the mark of a text.
     *
     * @param marked the text with the mark
     * @return the answer
     */
    @Nullable
    private static SignatureHelp ask(@NotNull final String marked) {
        final int offset = marked.indexOf(CARET);
        try (XiniAnalysis fixture = open(marked.replace(CARET, ""))) {
            return fixture.analysis().signatureHelp(new FilePosition(fixture.file(), offset),
                    SignatureHelpTrigger.invoked(), Cancellation.NONE);
        }
    }

    /**
     * Opens a text beside the included file.
     *
     * @param text the text
     * @return the open document
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(),
                new MapFileLoader().put("file:///w/b.xini", INCLUDED));
    }

    /**
     * Returns the one signature of an answer.
     *
     * @param help the answer
     * @return its signature
     */
    @NotNull
    private static Signature only(@Nullable final SignatureHelp help) {
        assertThat(help).isNotNull();
        assertThat(help.signatures()).hasSize(1);
        return help.signatures().getFirst();
    }

    /**
     * Writes an answer with its marked parameter.
     *
     * @param help the answer
     * @return the label of the signature
     */
    @NotNull
    private static String shown(@Nullable final SignatureHelp help) {
        final Signature signature = only(help);
        final Integer active = help.activeParameter();
        if (active == null) {
            return signature.label();
        }
        final TextRange range = signature.parameters().get(active).label();
        return signature.label().substring(0, range.start()) + '«'
                + signature.label().substring(range.start(), range.end()) + '»'
                + signature.label().substring(range.end());
    }
}
