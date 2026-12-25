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

package de.splatgames.aether.xini.model.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies type diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTypeCodesTest {

    @Test
    @DisplayName("type codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniTypeCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniTypeCodes.codes"),
                new CodeRange(1100, 1100, "unknown type"), new CodeRange(1102, 1102, "type mismatch"),
                new CodeRange(1104, 1108, "conversion and declarations"),
                new CodeRange(1112, 1117, "declared type details"),
                new CodeRange(1121, 1130, "quantity declarations and unit literals"),
                new CodeRange(1132, 1133, "quantity type visibility and modules"),
                new CodeRange(2812, 2812, "public visibility"),
                new CodeRange(2813, 2813, "unit names that are script words"));
    }

    @Test
    @DisplayName("the enum declares twenty-seven codes in identifier order")
    void declaresCodesInOrder() {
        assertThat(XiniTypeCodes.values()).extracting(XiniTypeCodes::id).containsExactly(
                "XINI1100", "XINI1102", "XINI1104", "XINI1105", "XINI1106", "XINI1107", "XINI1108",
                "XINI1112", "XINI1113", "XINI1114", "XINI1115", "XINI1116", "XINI1117", "XINI1121",
                "XINI1122", "XINI1123", "XINI1124", "XINI1125", "XINI1126", "XINI1127", "XINI1128",
                "XINI1129", "XINI1130", "XINI1132", "XINI1133", "XINI2812", "XINI2813");
    }

    @Test
    @DisplayName("type templates render typed arguments exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniTypeCodes.UNKNOWN_TYPE.message(Arg.type("name", "integer")).toPlainString())
                        .isEqualTo("unknown type `integer`"),
                () -> assertThat(XiniTypeCodes.TYPE_MISMATCH.message(Arg.code("key", "port"),
                        Arg.type("type", "int"), Arg.text("kind", "text"), Arg.code("text", "80a"))
                        .toPlainString()).isEqualTo("`80a` is text, but `port` needs `int`"),
                () -> assertThat(XiniTypeCodes.DECLARED_TYPE_DIFFERS.message(Arg.code("key", "port"),
                        Arg.type("type", "int"), Arg.code("file", "base.xini"), Arg.type("other", "long"))
                        .toPlainString()).isEqualTo("`port` is declared `int` in `base.xini` and `long` here"),
                () -> assertThat(XiniTypeCodes.CHAR_LENGTH.message(Arg.number("count", 2)).toPlainString())
                        .isEqualTo("`char` needs exactly one character, found 2"),
                () -> assertThat(XiniTypeCodes.QUANTITY_BASE_NOT_INTEGER.message(
                                Arg.type("type", "double")).toPlainString())
                        .isEqualTo("the base type of a quantity type must be an integer type, found `double`"),
                () -> assertThat(XiniTypeCodes.QUANTITY_NAME_RESERVED.message(
                                Arg.type("name", "Result"), Arg.text("reason", "a prelude type of scripts"))
                        .toPlainString()).isEqualTo(
                                "`Result` cannot name a quantity type: it is a prelude type of scripts"),
                () -> assertThat(XiniTypeCodes.QUANTITY_DECLARED_TWICE.message(
                                Arg.type("name", "Ticks")).toPlainString())
                        .isEqualTo("quantity type `Ticks` is declared twice in this file"),
                () -> assertThat(XiniTypeCodes.UNIT_NAME_RESERVED.message(
                                Arg.code("unit", "min"), Arg.text("reason", "a built-in unit")).toPlainString())
                        .isEqualTo("`min` cannot be a unit name: it is a built-in unit"),
                () -> assertThat(XiniTypeCodes.UNIT_DEFINED_TWICE.message(
                                Arg.code("unit", "t"), Arg.type("type", "Ticks")).toPlainString())
                        .isEqualTo("unit `t` is defined twice in `Ticks`"),
                () -> assertThat(XiniTypeCodes.QUANTITY_WITHOUT_BASE_UNIT.message(
                                Arg.type("type", "Ticks")).toPlainString())
                        .isEqualTo("quantity type `Ticks` has no base unit; exactly one unit must be `= 1`"),
                () -> assertThat(XiniTypeCodes.UNITS_SAME_FACTOR.message(
                                Arg.code("a", "t"), Arg.code("b", "tick"), Arg.type("type", "Ticks"))
                        .toPlainString()).isEqualTo("units `t` and `tick` of `Ticks` have the same factor"),
                () -> assertThat(XiniTypeCodes.INVALID_UNIT_FACTOR.message(
                                Arg.code("unit", "sec"), Arg.text("reason", "`t` is defined below `sec`"))
                        .toPlainString()).isEqualTo("invalid factor of unit `sec`: `t` is defined below `sec`"),
                () -> assertThat(XiniTypeCodes.UNIT_NOT_OF_TYPE.message(
                                Arg.code("unit", "hp"), Arg.type("type", "Ticks")).toPlainString())
                        .isEqualTo("`hp` is not a unit of `Ticks`"),
                () -> assertThat(XiniTypeCodes.MALFORMED_UNIT_LITERAL.message(
                                Arg.code("text", "30sec1minute"), Arg.text("reason", "units must descend"))
                        .toPlainString()).isEqualTo(
                                "`30sec1minute` is not a valid amount: units must descend"),
                () -> assertThat(XiniTypeCodes.UNIT_NAME_SCRIPT_WORD.message(Arg.code("unit", "in"),
                                Arg.type("type", "Len"), Arg.code("example", "n * 1in")).toPlainString())
                        .isEqualTo("unit `in` of `Len` is a reserved word in scripts and has no postfix form;"
                                + " scripts write `n * 1in`"));
    }

    @Test
    @DisplayName("override kind is the one type lint")
    void exposesLintPolicy() {
        assertAll(
                () -> assertThat(XiniTypeCodes.OVERRIDE_CHANGES_KIND.lint().name())
                        .isEqualTo("override-changes-kind"),
                () -> assertThat(XiniTypeCodes.OVERRIDE_CHANGES_KIND.lint().defaultLevel())
                        .isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniTypeCodes.OVERRIDE_CHANGES_KIND.lint().group()).isNull(),
                () -> assertThat(XiniTypeCodes.TYPE_MISMATCH.lint()).isNull());
    }

    @Test
    @DisplayName("every type explanation starts with its identifier and contains visible text")
    void explanationsArePresentAndVisible() {
        for (final XiniTypeCodes code : XiniTypeCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertAll(
                    () -> assertThat(explanation).startsWith("# " + code.id()).contains("```text\n"),
                    () -> assertThat(explanation.codePoints().boxed().toList())
                            .allMatch(character -> character == '\n'
                                    || (character >= 0x20
                                    && !Character.isISOControl(character)
                                    && Character.getType(character) != Character.FORMAT)));
        }
    }
}
