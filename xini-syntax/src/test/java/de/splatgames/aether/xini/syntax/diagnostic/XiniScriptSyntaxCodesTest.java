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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies script-syntax diagnostic declarations, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniScriptSyntaxCodesTest {

    /**
     * Verifies the committed code lock and explanation-resource contracts.
     */
    @Test
    @DisplayName("script syntax codes match their lock file range and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniScriptSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniScriptSyntaxCodes.codes"),
                new CodeRange(2_000, 2_099, "script language: lexing, names, types, checks"),
                new CodeRange(2_100, 2_199, "script expressions and statements"));
    }

    /**
     * Verifies severity, ordering, ownership and lint metadata.
     */
    @Test
    @DisplayName("script syntax code metadata is stable")
    void metadataIsStable() {
        assertAll(
                () -> assertThat(XiniScriptSyntaxCodes.values()).extracting(XiniScriptSyntaxCodes::id)
                        .containsExactly("XINI2001", "XINI2002", "XINI2003", "XINI2004", "XINI2005", "XINI2006",
                                "XINI2007", "XINI2008", "XINI2009", "XINI2010", "XINI2012", "XINI2013", "XINI2015",
                                "XINI2016", "XINI2017", "XINI2100", "XINI2103", "XINI2104", "XINI2105", "XINI2106",
                                "XINI2107", "XINI2108", "XINI2111", "XINI2112", "XINI2113", "XINI2114", "XINI2115",
                                "XINI2116", "XINI2117", "XINI2118"),
                () -> assertThat(XiniScriptSyntaxCodes.values()).filteredOn(code -> code.id().equals("XINI2003")
                                || code.id().equals("XINI2012") || code.id().equals("XINI2015"))
                        .allSatisfy(code -> assertThat(code.defaultSeverity()).isEqualTo(Severity.WARNING)),
                () -> assertThat(XiniScriptSyntaxCodes.values()).filteredOn(code -> !code.id().equals("XINI2003")
                                && !code.id().equals("XINI2012") && !code.id().equals("XINI2015"))
                        .allSatisfy(code -> assertThat(code.defaultSeverity()).isEqualTo(Severity.ERROR)),
                () -> assertThat(XiniScriptSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code.lint()).isNull()),
                () -> assertThat(XiniScriptSyntaxCodes.values())
                        .allSatisfy(code -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE)));
    }

    /**
     * Binds every parameterized template and pins brace rendering.
     */
    @Test
    @DisplayName("script syntax templates render exact user messages")
    void rendersEveryTemplateAsSpecified() {
        assertAll(
                () -> assertThat(XiniScriptSyntaxCodes.TEXT_AFTER_COMPUTED_VALUE.message().toPlainString())
                        .isEqualTo("a computed value must be the whole value; unexpected text after `}`"),
                () -> assertThat(XiniScriptSyntaxCodes.SEMICOLON_IN_LINE_BODY.message(
                                Arg.text("problem", "is not needed here; remove it")).toPlainString())
                        .isEqualTo("`;` is not needed here; remove it"),
                () -> assertThat(XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN.message(
                                Arg.text("scripts", "2 scripts"),
                                Arg.text("reason", "execution is denied")).toPlainString())
                        .isEqualTo("2 scripts in this file will not run: execution is denied"),
                () -> assertThat(XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER.message(
                                Arg.code("char", "$")).toPlainString())
                        .isEqualTo("unexpected character `$` in a script"),
                () -> assertThat(XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER.message(
                                Arg.code("char", "U+00A0")).toPlainString())
                        .isEqualTo("unexpected character `U+00A0` in a script"),
                () -> assertThat(XiniScriptSyntaxCodes.EXPECTED_SYNTAX.message(
                                Arg.text("expected", "an expression"), Arg.text("found", "the end of the body"))
                                .toPlainString())
                        .isEqualTo("expected an expression, found the end of the body"),
                () -> assertThat(XiniScriptSyntaxCodes.STRUCT_LITERAL_IN_HEAD.message().toPlainString())
                        .isEqualTo("struct literal is not allowed here; wrap it in parentheses"),
                () -> assertThat(XiniScriptSyntaxCodes.CHAINED_COMPARISON.message().toPlainString())
                        .isEqualTo("comparison operators cannot be chained"),
                () -> assertThat(XiniScriptSyntaxCodes.MISSING_TAIL_EXPRESSION.message().toPlainString())
                        .isEqualTo("this block gives no value; its last line must be a value"),
                () -> assertThat(XiniScriptSyntaxCodes.RETURN_OUTSIDE_FUNCTION.message().toPlainString())
                        .isEqualTo("`return` outside of a function"),
                () -> assertThat(XiniScriptSyntaxCodes.JUMP_OUTSIDE_LOOP.message().toPlainString())
                        .isEqualTo("`break` or `continue` outside of a loop, or `break` with a value outside "
                                + "of `loop`"),
                () -> assertThat(XiniScriptSyntaxCodes.FORMAT_SPECIFICATION_RESERVED.message().toPlainString())
                        .isEqualTo("format specifications in interpolations are reserved"),
                () -> assertThat(XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP.message(
                                Arg.number("limit", 128)).toPlainString())
                        .isEqualTo("script nested deeper than 128"));
    }
}
