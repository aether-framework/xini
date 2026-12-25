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

package de.splatgames.aether.xini.syntax.parse;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that a word of another language is one error and is read as what it means.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Words of other languages")
final class BorrowedWordsTest {

    /**
     * Checks that such a word is reported alone and that the tree shows the construct that is meant.
     *
     * @param marked a body with {@code ^} in front of the reported word
     * @param word the reported word
     * @param node the node that the tree holds
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            { ^var price = 4; price }                          ~ var       ~ LET_STMT@
            { ^val price: int = 4; price }                     ~ val       ~ LET_STMT@
            { if a { 1 } ^elif b { 2 } else { 3 } }            ~ elif      ~ IF_EXPR@
            { if a { 1 } ^elseif b { 2 } else { 3 } }          ~ elseif    ~ IF_EXPR@
            { ^switch a { 1 => 2, _ => 3 } }                   ~ switch    ~ MATCH_ARM@
            { ^switch (a) { case 1: return 2; default: 3 } }   ~ switch    ~ ERROR@
            { ^short price = 4; price }                        ~ short     ~ LET_STMT@
            { a == ^null }                                     ~ null      ~ ERROR@
            { let port = ^new Port(80); port }                 ~ new       ~ CALL_EXPR@
            { let port = ^new Port { number: 80 }; port }      ~ new       ~ STRUCT_EXPR@
            { let four = ^unsafe { 4 }; four }                 ~ unsafe    ~ BLOCK_EXPR@
            { ^var (x, y) = (1, 2); x + y }                    ~ var       ~ TUPLE_PATTERN@
            { ^var (x, y): (int, int) = (1, 2); x + y }        ~ var       ~ TUPLE_PATTERN@
            { ^var mut n = 1; n += 1; n }                      ~ var       ~ LET_STMT@
            { ^val mut n = 1; n += 1; n }                      ~ val       ~ LET_STMT@
            """)
    @DisplayName("a borrowed word is one error, and what it means stands in the tree")
    void reportsTheWordAlone(@NotNull final String marked, @NotNull final String word, @NotNull final String node) {
        final String source = "script { fn f(a: int, b: bool) -> int " + marked + " }\n";
        final int start = source.indexOf('^');
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(source.replace("^", ""));

        assertThat(parsed.diagnostics()).containsExactly("XINI2106@" + start + ".." + (start + word.length()));
        assertThat(parsed.dump()).contains(node);
        assertThat(parsed.tree().text()).isEqualTo(source.replace("^", ""));
    }

    /**
     * Checks that the message names the word and leaves what to write to the help.
     */
    @Test
    @DisplayName("the message says what is wrong, and only the help what to write")
    void saysTheHelpOnce() {
        final ScriptParseSupport.Parsed parsed =
                ScriptParseSupport.parse("script { fn f() -> int { var price = 4; price } }\n");

        assertThat(parsed.reported()).singleElement().satisfies(found -> {
            assertThat(found.message().toPlainString()).isEqualTo("`var` is not part of XINI script");
            assertThat(found.notes()).singleElement()
                    .satisfies(help -> assertThat(help.message().toPlainString())
                            .isEqualTo("write `let` or `let mut`"));
        });
    }

    /**
     * Checks that a variable that begins with its type is one error at the type.
     */
    @Test
    @DisplayName("a type in front of a name asks for `let`")
    void asksForLetInFrontOfAType() {
        final ScriptParseSupport.Parsed parsed =
                ScriptParseSupport.parse("script { fn f() -> int { int price = 4; price } }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@25..28");
        assertThat(parsed.reported().getFirst().message().toPlainString())
                .isEqualTo("expected `let`, found identifier");
        assertThat(parsed.dump()).contains("LET_STMT@");
    }

    /**
     * Checks that a long row of words or signs in front of a value is one error and takes no depth.
     *
     * @param unit the part that is repeated 20,000 times
     * @param code the only reported code
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            new                ~ XINI2106
            move               ~ XINI2106
            ref                ~ XINI2106
            new ref move       ~ XINI2106
            &                  ~ XINI2106
            * &                ~ XINI2106
            """)
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a row of 20,000 words in front of a value is one error")
    void readsLongRowsOfWords(@NotNull final String unit, @NotNull final String code) {
        final String source = "a = ${ " + (unit + " ").repeat(20_000) + "1 }\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(source);

        assertThat(parsed.diagnostics().stream().map(found -> found.substring(0, 8)))
                .containsExactly(code);
        assertThat(parsed.tree().text()).isEqualTo(source);
    }

    /**
     * Checks that a word that XINI does not take for itself stays a name where one is meant.
     *
     * @param body the body of a function
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            { switch(a) }
            { let switch = 1; switch }
            { let def = 1; def + 2 }
            { let elif = 1; if b { 1 } else { elif } }
            { match a { switch => switch } }
            { function(a) + func }
            { if switch(a) { return 1; } 0 }
            { if b && switch(a) { 1 } else if switch(a) { 2 } else { 3 } }
            { while switch(1) { } 0 }
            { for x in switch(1) { } for x in 0..switch(3) { } 0 }
            { match switch(a) { 1 => 2, _ => 3 } }
            { if let Some(x) = switch(a) { x } else { 0 } }
            { match a { 1 if switch(a) => 2, _ => 3 } }
            { if b { return 1; } elif(a) }
            { let switch = 4; switch -1 }
            { let switch = [1]; switch[0] }
            { let switch = b; if switch { 1 } else { 2 } }
            """)
    @DisplayName("words that XINI does not reserve stay names")
    void keepsNames(@NotNull final String body) {
        assertThat(ScriptParseSupport.parse("script { fn f(a: int, b: bool) -> int " + body + " }\n").diagnostics())
                .isEmpty();
    }
}
