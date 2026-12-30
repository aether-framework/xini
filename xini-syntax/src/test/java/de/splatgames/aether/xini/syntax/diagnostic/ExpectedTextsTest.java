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

package de.splatgames.aether.xini.syntax.diagnostic;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests of the wording of errors about a token that cannot stand at its place.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("expected and missing tokens")
class ExpectedTextsTest {

    /**
     * Checks that only punctuation that closes nothing is called missing, before anything but another mark, and
     * that kinds of tokens are named as in a sentence.
     *
     * @param expected fixed grammar phrase
     * @param found display name of what stands there
     * @param message expected message
     */
    @ParameterizedTest(name = "{2}")
    @CsvSource(delimiter = '|', value = {
            "`:` or `=` | key | missing `:` or `=` before the key",
            "`;` | integer | missing `;` before the integer",
            "`;` | identifier | missing `;` before the name",
            "`;` | `const` | missing `;` before `const`",
            "`=>` | `->` | expected `=>`, found `->`",
            "`{` | `(` | expected `{`, found `(`",
            "`=` | `(` | missing `=` before `(`",
            "`=>` | `-` | missing `=>` before `-`",
            "`;` | `}` | missing `;` before `}`",
            "`:` or `=` | `,` | expected `:` or `=`, found `,`",
            "`,` or `)` | `=` | expected `,` or `)`, found `=`",
            "`,` or `>` | identifier | expected `,` or `>`, found a name",
            "`]` | text | expected `]`, found text",
            "`,`, `;` or `=` | the end of the line | missing `,`, `;` or `=` at the end of the line",
            "`;` | the end of the script | missing `;` at the end of the script",
            "`;` | end of string | missing `;` before the end of the string",
            "`fn` | identifier | expected `fn`, found a name",
            "a block or `=` | integer | expected a block or `=`, found an integer",
            "`;` or the end of the block | `..` | expected `;` or the end of the block, found `..`",
            "a value | error token | expected a value, found text",
            "a value | end of input | expected a value, found the end of the input",
            "a value | the end of the line | expected a value, found the end of the line"
    })
    @DisplayName("a mark is missing, everything else is expected")
    void wordsWhatIsExpected(@NotNull final String expected,
                             @NotNull final String found,
                             @NotNull final String message) {
        assertThat(ExpectedTexts.expected(XiniScriptSyntaxCodes.EXPECTED_SYNTAX, expected, found).toPlainString())
                .isEqualTo(message);
    }

    /**
     * Checks the message where nothing tells what could stand at the place.
     *
     * @param found display name of what stands there
     * @param message expected message
     */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', value = {
            "identifier | unexpected name",
            "`)` | unexpected `)`",
            "the end of the input | unexpected end of the input",
            "end of string | unexpected end of the string"
    })
    @DisplayName("an unexpected token is named without an article")
    void wordsWhatIsUnexpected(@NotNull final String found, @NotNull final String message) {
        assertThat(ExpectedTexts.unexpected(found).toPlainString()).isEqualTo(message);
    }
}
