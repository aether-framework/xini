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

package de.splatgames.aether.xini.examples.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled lexer example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexerExamplesTest {

    @Test
    @DisplayName("the INI token example retains text offsets flags and line ending")
    void iniTokensReturnsTheTokenDump() {
        assertEquals("""
                KEY_TEXT@0..4 "port" [AT_LINE_START]
                WHITESPACE@4..5 " "
                EQUALS@5..6 "="
                WHITESPACE@6..7 " "
                BARE_VALUE@7..11 "8080"
                NEWLINE@11..12 "\\n"
                EOF@12..12 "" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                """, LexerExamples.iniTokens());
    }

    @Test
    @DisplayName("the script token example marks its closing delimiter")
    void scriptTokensCarryTheRegionEndFlag() {
        assertEquals(14, LexerExamples.scriptTokens().size());
        assertTrue(LexerExamples.regionEndFlag());
    }

    @Test
    @DisplayName("the XINI token example retains type and inline comment tokens")
    void xiniTokensReturnsTheTokenDump() {
        assertEquals("""
                KEY_TEXT@0..4 "port" [JOINT_WITH_NEXT,AT_LINE_START]
                COLON@4..5 ":"
                WHITESPACE@5..6 " "
                IDENT@6..9 "int"
                WHITESPACE@9..10 " "
                EQUALS@10..11 "="
                WHITESPACE@11..12 " "
                BARE_VALUE@12..16 "8080"
                WHITESPACE@16..17 " "
                SEMI_COMMENT@17..26 "; default"
                NEWLINE@26..27 "\\n"
                EOF@27..27 "" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                """, LexerExamples.xiniTokens());
    }

    @Test
    @DisplayName("the documentation line example finds the name outside the code span")
    void docLineNamesSkipsTheCodeSpan() {
        assertEquals(1, LexerExamples.docLineNames().size());
        assertEquals(11, LexerExamples.docLineNames().get(0).start());
        assertEquals(12, LexerExamples.docLineNames().get(0).end());
    }
}
