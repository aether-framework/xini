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
package de.splatgames.aether.xini.script.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies script diagnostic declarations, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniScriptCodesTest {

    @Test
    @DisplayName("script codes match their lock ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniScriptCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniScriptCodes.codes"),
                new CodeRange(2201, 2204, "script names"),
                new CodeRange(2206, 2206, "names that are both an item and a key"),
                new CodeRange(2208, 2210, "script item kinds and members"),
                new CodeRange(2211, 2212, "unit names of unit literals"),
                new CodeRange(2300, 2308, "script types and operators"),
                new CodeRange(2309, 2312, "early returns, struct fields and mutability"),
                new CodeRange(2313, 2317, "conditions, unsigned negation, map keys, text and constants"),
                new CodeRange(2318, 2318, "results of checks"),
                new CodeRange(2319, 2321, "recursive and optional types, conversions"),
                new CodeRange(2322, 2322, "character literals"),
                new CodeRange(2323, 2323, "postfix unit receivers"),
                new CodeRange(2324, 2324, "malformed unit literals"),
                new CodeRange(2325, 2325, "bodies without their result"),
                new CodeRange(2401, 2409, "patterns and their coverage"),
                new CodeRange(2501, 2505, "configuration paths and cycles"),
                new CodeRange(2506, 2506, "values derived from a secret"),
                new CodeRange(2507, 2507, "paths without a value"),
                new CodeRange(2510, 2510, "overrides that change the kind of a key"),
                new CodeRange(2511, 2513, "undeclared reads, quoted segments and module visibility"),
                new CodeRange(2601, 2607, "writes to keys"),
                new CodeRange(2609, 2610, "writes in closures and their capability"),
                new CodeRange(2611, 2617, "host functions and capabilities"),
                new CodeRange(2618, 2618, "functions that write, as values"),
                new CodeRange(2619, 2619, "undeclared capabilities"),
                new CodeRange(2801, 2802, "unused values and shadowing"),
                new CodeRange(2806, 2806, "floating-point equality"),
                new CodeRange(2808, 2808, "redundant modifiers"),
                new CodeRange(2811, 2811, "bindings that look like variants"),
                new CodeRange(2814, 2814, "names that hide a check function"));
    }

    @Test
    @DisplayName("the enum declares codes in identifier order and two of them as lints")
    void declaresCodesInOrder() {
        assertThat(XiniScriptCodes.values()).extracting(XiniScriptCodes::id)
                .containsExactly("XINI2201", "XINI2202", "XINI2203", "XINI2204", "XINI2206", "XINI2208", "XINI2209",
                        "XINI2210", "XINI2211", "XINI2212",
                        "XINI2300", "XINI2301", "XINI2302", "XINI2303", "XINI2304", "XINI2305",
                        "XINI2306", "XINI2307", "XINI2308", "XINI2309", "XINI2310", "XINI2311", "XINI2312",
                        "XINI2313", "XINI2314", "XINI2315", "XINI2316", "XINI2317", "XINI2318", "XINI2319",
                        "XINI2320", "XINI2321", "XINI2322", "XINI2323", "XINI2324", "XINI2325", "XINI2401", "XINI2402",
                        "XINI2403",
                        "XINI2404",
                        "XINI2405", "XINI2406", "XINI2407", "XINI2408", "XINI2409", "XINI2501", "XINI2502", "XINI2503",
                        "XINI2504", "XINI2505", "XINI2506", "XINI2507", "XINI2510", "XINI2511", "XINI2512", "XINI2513",
                        "XINI2601", "XINI2602", "XINI2603", "XINI2604", "XINI2605", "XINI2606", "XINI2607",
                        "XINI2609", "XINI2610", "XINI2611", "XINI2612", "XINI2613", "XINI2614", "XINI2615",
                        "XINI2616", "XINI2617", "XINI2618", "XINI2619", "XINI2801", "XINI2802", "XINI2806",
                        "XINI2808", "XINI2811", "XINI2814");
        assertThat(XiniScriptCodes.values()).filteredOn(code -> code.lint() != null)
                .containsExactly(XiniScriptCodes.MISSING_CATCH_ALL, XiniScriptCodes.UNDECLARED_KEY_READ,
                        XiniScriptCodes.CHECK_FUNCTION_HIDDEN);
    }

    @Test
    @DisplayName("type placeholders preserve the raising site's chosen formatting")
    void rendersTemplates() {
        assertThat(XiniScriptCodes.TYPE_NOT_HOST_PASSABLE.message(
                Arg.text("type", "a tuple")).toPlainString())
                .isEqualTo("a tuple cannot cross the host boundary");
        assertThat(XiniScriptCodes.TYPE_NOT_KEY_STORABLE.message(Arg.type("type", "(int, int)"),
                Arg.text("position", "a computed value")).toPlainString())
                .isEqualTo("`(int, int)` cannot be the type of a computed value");
    }

    @Test
    @DisplayName("the typing codes render their templates and keep their severities")
    void rendersTypingTemplates() {
        assertThat(XiniScriptCodes.MISMATCHED_TYPES.message(Arg.type("expected", "int"), Arg.text("verb", "is"),
                Arg.type("found", "string")).toPlainString()).isEqualTo("expected `int`, but this is `string`");
        assertThat(XiniScriptCodes.TYPES_DO_NOT_MIX.message(Arg.type("left", "int"), Arg.type("right", "long"),
                Arg.code("op", "*")).toPlainString())
                .isEqualTo("`int` and `long` do not mix in `*`; convert one side explicitly");
        assertThat(XiniScriptCodes.LITERAL_DOES_NOT_FIT.message(Arg.code("text", "256"), Arg.type("type", "u8"))
                .toPlainString()).isEqualTo("`256` does not fit `u8`");
        assertThat(XiniScriptCodes.CANNOT_INFER.message(Arg.code("name", "x"),
                Arg.text("advice", "write it after the name")).toPlainString())
                .isEqualTo("the type of `x` is not clear; write it after the name");
        assertThat(XiniScriptCodes.NOT_CALLABLE.message(Arg.type("type", "int")).toPlainString())
                .isEqualTo("`int` is not a function");
        assertThat(XiniScriptCodes.OPERATOR_NOT_DEFINED.message(Arg.code("op", "+"), Arg.type("type", "bool"))
                .toPlainString()).isEqualTo("operator `+` is not defined for `bool`");
        assertThat(XiniScriptCodes.NO_MEMBER.message(Arg.text("what", "field or method"), Arg.code("name", "cores"),
                Arg.type("type", "Server")).toPlainString()).isEqualTo("no field or method `cores` on type `Server`");
        assertThat(XiniScriptCodes.NO_MEMBER.message(Arg.text("what", "field, method or unit"),
                Arg.code("name", "parsec"), Arg.type("type", "int")).toPlainString())
                .isEqualTo("no field, method or unit `parsec` on type `int`");
        assertThat(XiniScriptCodes.NOT_AN_INTEGER.message(Arg.type("base", "int"), Arg.type("type", "long"))
                .toPlainString()).isEqualTo("a postfix unit needs an integer that `int` contains, found `long`");
        assertThat(XiniScriptCodes.UNQUALIFIED_VARIANT.message(Arg.code("path", "Sink::Console")).toPlainString())
                .isEqualTo("enum variants are written qualified: `Sink::Console`");
        assertThat(XiniScriptCodes.STRUCT_FIELD.message(Arg.code("name", "Server"), Arg.text("problem", "has no"),
                Arg.code("field", "port")).toPlainString()).isEqualTo("struct `Server` has no field `port`");
        assertThat(XiniScriptCodes.NOT_DISPLAYABLE.message(Arg.type("type", "List<int>")).toPlainString())
                .isEqualTo("`List<int>` cannot be written as text; convert it first");
        assertThat(XiniScriptCodes.NOT_MUTABLE.message(Arg.code("name", "x"),
                Arg.text("problem", "cannot be changed: it is declared without `mut`")).toPlainString())
                .isEqualTo("`x` cannot be changed: it is declared without `mut`");
        assertThat(XiniScriptCodes.TRY_NOT_ALLOWED.message(Arg.text("problem",
                "needs a body that returns `Result<_, string>`")).toPlainString())
                .isEqualTo("`?` needs a body that returns `Result<_, string>`");
        assertThat(XiniScriptCodes.CAPTURED_ASSIGNMENT.message(Arg.code("name", "sum")).toPlainString())
                .isEqualTo("a closure cannot change `sum`, which is declared outside it");
        assertThat(XiniScriptCodes.EXPECTED_BOOLEAN.message(Arg.text("verb", "is"),
                Arg.type("type", "int")).toPlainString())
                .isEqualTo("expected `bool`, but this is `int`");
        assertThat(XiniScriptCodes.NEGATED_UNSIGNED.message(Arg.type("type", "u8")).toPlainString())
                .isEqualTo("cannot negate a value of unsigned type `u8`");
        assertThat(XiniScriptCodes.CHAR_LENGTH.message(Arg.number("n", 2)).toPlainString())
                .isEqualTo("a char is exactly one character, found 2");
        assertThat(XiniScriptCodes.UNUSED.message(Arg.text("what", "this value")).toPlainString())
                .isEqualTo("this value is never used");
        assertThat(XiniScriptCodes.SHADOW_CHANGES_TYPE.message(Arg.code("name", "x")).toPlainString())
                .isEqualTo("this second `x` has another type than the first one");
        assertThat(XiniScriptCodes.FLOAT_EQUALITY.message(Arg.code("op", "=="),
                Arg.type("type", "double")).toPlainString())
                .isEqualTo("`==` on `double` values is rarely exact");
        assertThat(XiniScriptCodes.WRONG_ARGUMENT_COUNT.spec().summary()).isEqualTo("wrong argument count");
        assertThat(XiniScriptCodes.UNKNOWN_UNIT.message(Arg.text("what", "unit `sec` in scope")).toPlainString())
                .isEqualTo("no unit `sec` in scope");
        assertThat(XiniScriptCodes.UNKNOWN_UNIT.message(Arg.text("what", "unit `nope` in `Ticks`")).toPlainString())
                .isEqualTo("no unit `nope` in `Ticks`");
        assertThat(XiniScriptCodes.AMBIGUOUS_UNIT.message(Arg.code("unit", "sec"), Arg.type("a", "Ticks"),
                Arg.type("b", "Frames")).toPlainString()).isEqualTo("unit `sec` is declared by `Ticks` and `Frames`");
        assertThat(XiniScriptCodes.MALFORMED_UNIT_LITERAL.message(Arg.code("text", "0.5hp"),
                Arg.type("type", "Health"), Arg.text("reason", "a fraction before the last amount")).toPlainString())
                .isEqualTo("`0.5hp` is not a valid `Health`: a fraction before the last amount");
        assertThat(List.of(XiniScriptCodes.UNUSED, XiniScriptCodes.SHADOW_CHANGES_TYPE,
                XiniScriptCodes.FLOAT_EQUALITY))
                .allSatisfy(code -> assertThat(code.defaultSeverity().name()).isEqualTo("WARNING"));
        assertThat(List.of(XiniScriptCodes.MISMATCHED_TYPES, XiniScriptCodes.UNKNOWN_UNIT,
                XiniScriptCodes.AMBIGUOUS_UNIT, XiniScriptCodes.MALFORMED_UNIT_LITERAL))
                .allSatisfy(code -> assertThat(code.defaultSeverity().name()).isEqualTo("ERROR"));
    }

    @Test
    @DisplayName("the codes about writes and checks render their templates and keep their severities")
    void rendersEffectTemplates() {
        assertThat(XiniScriptCodes.CHECK_RESULT.message(Arg.type("type", "int")).toPlainString())
                .isEqualTo("a check must be `bool` or `Result<(), string>`, found `int`");
        assertThat(XiniScriptCodes.DERIVED_FROM_SECRET.message(Arg.code("path", "db.password")).toPlainString())
                .isEqualTo("this value is derived from the secret `db.password`; mark it `secret`");
        assertThat(XiniScriptCodes.MUT_FN_CALL.message(Arg.code("path", "app.reset"),
                Arg.text("context", "a check")).toPlainString())
                .isEqualTo("`mut fn` `app.reset` cannot be called from a check");
        assertThat(XiniScriptCodes.WRITE_READ_ONLY.message(Arg.code("path", "app.k")).toPlainString())
                .isEqualTo("cannot write `app.k`: it is `read-only`");
        assertThat(XiniScriptCodes.WRITE_FINAL.message(Arg.code("path", "app.k"), Arg.code("module", "app.base"))
                .toPlainString()).isEqualTo("cannot write `app.k`: it is `final` in `app.base`");
        assertThat(XiniScriptCodes.NOT_WRITABLE.message(Arg.code("path", "app.k"), Arg.text("kind", "section"))
                .toPlainString()).isEqualTo("cannot write `app.k`: it is a section");
        assertThat(XiniScriptCodes.WRITE_TYPE.message(Arg.type("found", "string"), Arg.code("path", "app.port"),
                Arg.type("expected", "u16")).toPlainString())
                .isEqualTo("cannot write `string` to `app.port` of type `u16`");
        assertThat(XiniScriptCodes.WRITE_NOT_GRANTED.message(Arg.code("path", "app.reset")).toPlainString())
                .isEqualTo("`app.reset` writes keys, which this file may not do; calls to it will fail");
        assertThat(List.of(XiniScriptCodes.WRITE_NOT_GRANTED, XiniScriptCodes.REDUNDANT_FINAL))
                .allSatisfy(code -> assertThat(code.defaultSeverity().name()).isEqualTo("WARNING"));
        assertThat(List.of(XiniScriptCodes.WRITE_OUTSIDE_MUT_FN, XiniScriptCodes.SECRET_WRITES_OPEN,
                XiniScriptCodes.CLOSURE_WRITE, XiniScriptCodes.MUT_FN_VALUE, XiniScriptCodes.CHECK_RESULT))
                .allSatisfy(code -> assertThat(code.defaultSeverity().name()).isEqualTo("ERROR"));
    }

    @Test
    @DisplayName("the host boundary codes are errors and render their templates")
    void rendersHostTemplates() {
        assertThat(XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED.message(Arg.code("name", "load")).toPlainString())
                .isEqualTo("no host function `load` is registered");
        assertThat(XiniScriptCodes.HOST_SIGNATURE_DIFFERS.message(Arg.code("name", "load"),
                Arg.code("declared", "fn() -> int"), Arg.code("registered", "fn() -> long")).toPlainString())
                .isEqualTo("host function `load`: declared `fn() -> int`, registered `fn() -> long`");
        assertThat(XiniScriptCodes.CAPABILITY_NOT_GRANTED.message(Arg.code("name", "env(\"A\")")).toPlainString())
                .isEqualTo("capability `env(\"A\")` is not granted to this file");
        assertThat(XiniScriptCodes.VARIABLE_NOT_DECLARED.message().toPlainString())
                .isEqualTo("`env::get` needs a literal name declared by `extern env`");
        assertThat(XiniScriptCodes.HOST_FUNCTION_NOT_DECLARED.message(Arg.code("name", "load"),
                Arg.code("item", "extern fn load(...)")).toPlainString())
                .isEqualTo("host function `load` is not declared; add `extern fn load(...)`");
        assertThat(XiniScriptCodes.VOLATILE_NOT_ALLOWED.message().toPlainString())
                .isEqualTo("`@volatile` applies to `extern fn` only");
        assertThat(XiniScriptCodes.CAPABILITY_NOT_DECLARED.message(Arg.code("name", "clock"),
                Arg.code("item", "extern clock;")).toPlainString())
                .isEqualTo("capability `clock` is not declared; add `extern clock;`");
        assertThat(List.of(XiniScriptCodes.HOST_FUNCTION_NOT_REGISTERED, XiniScriptCodes.HOST_SIGNATURE_DIFFERS,
                XiniScriptCodes.CAPABILITY_NOT_GRANTED, XiniScriptCodes.VARIABLE_NOT_DECLARED,
                XiniScriptCodes.HOST_FUNCTION_NOT_DECLARED, XiniScriptCodes.VOLATILE_NOT_ALLOWED,
                XiniScriptCodes.CAPABILITY_NOT_DECLARED))
                .allSatisfy(code -> assertThat(code.defaultSeverity().name()).isEqualTo("ERROR"));
    }

    @Test
    @DisplayName("explanations start with their id contain visible text and no fenced block")
    void explanationsAreVisibleProse() {
        for (final XiniScriptCodes code : XiniScriptCodes.values()) {
            final String explanation = XiniCodeSpace.SPACE.explanation(code);
            assertThat(explanation).startsWith("# " + code.id()).doesNotContain("```");
            assertThat(explanation.codePoints().boxed().toList()).allMatch(character -> character == '\n'
                    || (character >= 0x20 && !Character.isISOControl(character)
                    && Character.getType(character) != Character.FORMAT));
        }
    }
}
