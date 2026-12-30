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

import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the lines and the colours of a declaration in a documentation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
final class DocSignatureTest {

    @Test
    @DisplayName("a generic method names its type parameters, parameters and types")
    void generics() {
        assertThat(words(DocSignature.of("fn map<U>(self, f: fn(T) -> U) -> List<U>", DocSignature.NO_PLACES)))
                .containsExactly("fn keyword", "map function", "U typeParameter", "self keyword", "f parameter",
                        "fn keyword", "T type", "U typeParameter", "List type", "U typeParameter");
    }

    @Test
    @DisplayName("a key shows its modifiers, its name and its type")
    void key() {
        assertThat(words(DocSignature.of("final secret ", "port", HighlightKind.PROPERTY, ": int",
                DocSignature.NO_PLACES))).containsExactly("final modifier", "secret modifier", "port property",
                "int type");
    }

    @Test
    @DisplayName("a name that is a word of the language keeps the colour of the name")
    void nameLikeAKeyword() {
        assertThat(words(DocSignature.of("", "type", HighlightKind.PROPERTY, ": string", DocSignature.NO_PLACES)))
                .containsExactly("type property", "string type");
    }

    @Test
    @DisplayName("a value is no type, its strings and numbers have their colours")
    void value() {
        assertThat(words(DocSignature.of("const LIMIT: int = 5 + other", DocSignature.NO_PLACES)))
                .containsExactly("const keyword", "LIMIT variable", "int type", "5 number");
        assertThat(words(DocSignature.of("", "MODE", HighlightKind.MACRO, ": string = \"a: b\"",
                DocSignature.NO_PLACES))).containsExactly("MODE macro", "string type", "\"a: b\" string");
    }

    @Test
    @DisplayName("a long function has one parameter on each line, also with commas inside a type")
    void longFunction() {
        assertThat(DocSignature.of("fn invoice(positions: Map<string, int>, discount: fn(int, int) -> int, "
                + "shipping: int) -> Invoice", DocSignature.NO_PLACES).text()).isEqualTo("""
                fn invoice(
                    positions: Map<string, int>,
                    discount: fn(int, int) -> int,
                    shipping: int
                ) -> Invoice""");
    }

    @Test
    @DisplayName("text that is no declaration stays as it is, and the tokens never overlap")
    void anyText() {
        for (final String text : List.of("", "(", "fn", "fn (", ">>>", "\"open", "fn f(" + "(".repeat(200), "a\nb: c",
                "\"" + "\\n".repeat(2_000), "x".repeat(5_000), "fn f(a: int" + ", b".repeat(40), "\uD83D\uDE00: int")) {
            final DocSignature signature = DocSignature.of(text, DocSignature.NO_PLACES);
            assertThat(signature.text()).isEqualTo(text);
            int end = 0;
            for (final DocSignature.Token token : signature.tokens()) {
                assertThat(token.start()).as(text).isGreaterThanOrEqualTo(end);
                assertThat(token.end()).as(text).isGreaterThan(token.start()).isLessThanOrEqualTo(text.length());
                end = token.end();
            }
        }
    }

    /**
     * Writes the coloured words of a declaration without its marks.
     *
     * @param signature the declaration
     * @return each word with its colour
     */
    @NotNull
    private static List<String> words(@NotNull final DocSignature signature) {
        return signature.tokens().stream().filter(token -> !token.kind().equals("operator"))
                .map(token -> signature.text().substring(token.start(), token.end()) + ' ' + token.kind()).toList();
    }
}
