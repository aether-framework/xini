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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.codeInsight.CodeInsightSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests the brackets one types.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Typing a bracket")
class XiniBracketTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("closes it where it is a bracket, and typing the closing one steps over it")
    @CsvSource(quoteCharacter = '\0', textBlock = """
            k = |      , ${ , k = ${|}      , }  , k = ${}|
            k = |      , [  , k = [|]       , ]  , k = []|
            k = [|]    , {  , k = [{|}]     , }  , k = [{}|]
            k = [| ]   , [  , k = [[|] ]    , ]  , k = [[]| ]
            k = ${f|}  , (  , k = ${f(|)}   , )  , k = ${f()|}
            unit u |   , {  , unit u {|}    , }  , unit u {}|
            |          , [  , [|]           , ]  , []|
            """)
    void closes(final String before, final String open, final String after, final String close, final String over) {
        assertEquals(after + "\n", this.typed(before + "\n", open));
        this.press(close);
        assertEquals(over + "\n", this.shown());
    }

    @Test
    @DisplayName("closes the bracket of a script inside a string")
    void closesInAString() {
        assertEquals("k = ${ \"a \\{|}\" }\n", this.typed("k = ${ \"a |\" }\n", "\\{"));
        this.press("n}");
        assertEquals("k = ${ \"a \\{n}|\" }\n", this.shown());
        assertEquals("fn f() -> text {\n  \"a \\{|} b\"\n}\n",
                this.typed("fn f() -> text {\n  \"a | b\"\n}\n", "\\{"));
        assertEquals("k = ${ \"\"\"\n  a \\{|}\n  \"\"\" }\n",
                this.typed("k = ${ \"\"\"\n  a |\n  \"\"\" }\n", "\\{"));
    }

    @Test
    @DisplayName("does not close the script of a string in front of its text or a second time")
    void keepsAScriptInAString() {
        assertEquals("k = ${ \"\\{|a}\" }\n", this.typed("k = ${ \"\\|a}\" }\n", "{"));
        assertEquals("k = ${ \"\\{| a}\" }\n", this.typed("k = ${ \"\\| a}\" }\n", "{"));
        assertEquals("k = \"\\{|\"\n", this.typed("k = \"\\|\"\n", "{"));
    }

    @ParameterizedTest
    @DisplayName("adds nothing in a text, in a comment and in front of a value")
    @CsvSource(quoteCharacter = '\0', textBlock = """
            k = foo|     , (, k = foo(|
            k = "a|"     , [, k = "a[|"
            ; a|         , {, ; a{|
            k = [|1]     , [, k = [[|1]
            k = ${|a}    , (, k = ${(|a}
            """)
    void addsNothing(final String before, final String key, final String after) {
        assertEquals(after + "\n", this.typed(before + "\n", key));
    }

    @ParameterizedTest
    @DisplayName("adds nothing in an INI file but for the header of a section")
    @CsvSource(quoteCharacter = '\0', textBlock = """
            k = |, {, k = {|
            k = |, [, k = [|
            k = |, (, k = (|
            |    , [, [|]
            """)
    void leavesIniAlone(final String before, final String key, final String after) {
        this.open("a.ini", before + "\n");
        this.asXini("ini");
        this.press(key);
        assertEquals(after + "\n", this.shown());
    }

    @Test
    @DisplayName("moves a closing bracket that is first on its line below the opening line, whatever its shape")
    void movesTheClosingBracket() {
        assertEquals("  k = ${\n    1\n  }|", this.typed("  k = ${\n    1\n      |", "}"));
        assertEquals("  k = [\n    1\n  ]|", this.typed("  k = [\n    1\n      |", "]"));
        assertEquals("k = ${\n  f(\n    1\n  )|\n}", this.typed("k = ${\n  f(\n    1\n      |\n}", ")"));
        assertEquals("k = {\n  a = [\n    1\n  ]|\n}\n", this.typed("k = {\n  a = [\n    1\n|\n}\n", "]"));
    }

    @Test
    @DisplayName("leaves a closing bracket where it is when it is text or closes nothing")
    void leavesOtherClosingBrackets() {
        assertEquals("k = a\n    }|", this.typed("k = a\n    |", "}"));
        assertEquals("k = \"\"\"\n    ]|\n  \"\"\"\n", this.typed("k = \"\"\"\n    |\n  \"\"\"\n", "]"));
        assertEquals("[a]\n    ]|\n", this.typed("[a]\n    |\n", "]"));
    }

    @Test
    @DisplayName("is taken back by undo together with what it added")
    void undoesInOneStep() {
        this.typed("k = |\n", "[");
        assertEquals("k = [|]\n", this.shown());
        this.undo();
        assertEquals("k = |\n", this.shown());
    }

    @Test
    @DisplayName("moves back first and is removed second when undo is pressed twice, as in Java")
    void undoesTheMoveFirst() {
        this.typed("k = [\n  1\n    |", "]");
        assertEquals("k = [\n  1\n]|", this.shown());
        this.undo();
        assertEquals("k = [\n  1\n    |", this.shown().replace("]", ""));
    }

    @Test
    @DisplayName("closes nothing when the setting for brackets is off")
    void followsTheSetting() {
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        settings.AUTOINSERT_PAIR_BRACKET = false;
        try {
            assertEquals("k = [|\n", this.typed("k = |\n", "["));
        } finally {
            settings.AUTOINSERT_PAIR_BRACKET = true;
        }
    }

    @Test
    @DisplayName("closes the brace of a block inside a script, whose own brace stays the script's")
    void closesABlockInAScript() {
        assertEquals("k = ${\n  if a {|}\n}\n", this.typed("k = ${\n  if a |\n}\n", "{"));
        assertEquals("k = ${ if a {|} }\n", this.typed("k = ${ if a | }\n", "{"));
        assertEquals("k = ${ if a {|}}\n", this.typed("k = ${ if a |}\n", "{"));
        assertEquals("k = ${ \"\\{ x {|} }\" }\n", this.typed("k = ${ \"\\{ x | }\" }\n", "{"));
        assertEquals("fn f() -> int {\n  if a {|}\n}\n", this.typed("fn f() -> int {\n  if a |\n}\n", "{"));
        assertEquals("k = {\n  a = {|}\n}\n", this.typed("k = {\n  a = |\n}\n", "{"));
        assertEquals("unit u {\n  unit v {|}\n}\n", this.typed("unit u {\n  unit v |\n}\n", "{"));
        assertEquals("k = ${\n  if a {|}\n}\nm = {b = 1}\n",
                this.typed("k = ${\n  if a |\n}\nm = {b = 1}\n", "{"));
        this.press("\n");
        assertEquals("k = ${\n  if a {\n      |\n  }\n}\nm = {b = 1}\n", this.shown());
    }

    @Test
    @DisplayName("adds one brace to a block in a script that has no closing brace yet")
    void closesABlockOnce() {
        assertEquals("k = ${ if a {|}\n", this.typed("k = ${ if a |\n", "{"));
        assertEquals("k = ${ if a {|}\n", this.typed("k = ${ if a {}|\n", "\b\b{"));
    }

    @Test
    @DisplayName("gives the platform the same pairs for every token it asks about")
    void keepsItsPairs() {
        final XiniBraceMatcher matcher = new XiniBraceMatcher();
        assertSame(matcher.getPairs(), matcher.getPairs());
    }
}
