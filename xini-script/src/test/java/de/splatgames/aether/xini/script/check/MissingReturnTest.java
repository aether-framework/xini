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

package de.splatgames.aether.xini.script.check;

import org.junit.jupiter.api.Test;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a body without its value is marked once, at its closing brace.
 *
 * <p>A {@code ^} in a source stands before the position that a diagnostic has to start at.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingReturnTest {

    /**
     * The start of every source.
     */
    private static final String HEADER = "#xini 1\n#scripts allow\nscript {\n";

    /**
     * Returns the functions that give no result, each with its marks.
     *
     * @return one row for each function
     */
    @NotNull
    static Stream<Arguments> missing() {
        return Stream.of(
                Arguments.of("an empty body", "fn f() -> i8 {\n^}"),
                Arguments.of("statements only", "fn f() -> i8 {\n    let a = 1;\n    let _b = a;\n^}"),
                Arguments.of("an if without else",
                        "fn f(c: bool) -> i8 {\n    if c {\n        return 1;\n    }\n^}"),
                Arguments.of("an if whose branches give nothing",
                        "fn f(c: bool) -> i8 {\n    if c {\n    } else {\n    }\n^}"),
                Arguments.of("a branch that gives nothing",
                        "fn f(c: bool) -> i8 {\n    if c {\n        1\n    } else {\n    ^}\n}"),
                Arguments.of("a match arm that gives nothing",
                        "fn f(n: int) -> i8 {\n    match n {\n        1 => 1,\n        _ => {\n        ^}\n"
                        + "    }\n}"),
                Arguments.of("a match that gives nothing",
                        "fn f(n: int) -> i8 {\n    match n {\n        1 => {}\n        _ => {}\n    }\n^}"),
                Arguments.of("a while", "fn f(c: bool) -> i8 {\n    while c {\n        return 1;\n    }\n^}"),
                Arguments.of("a for", "fn f() -> i8 {\n    for i in 0..3 {\n        return 1;\n    }\n^}"),
                Arguments.of("a value followed by a semicolon", "fn f() -> i8 {\n    1;\n^}"),
                Arguments.of("a closure with a result",
                        "fn f() -> i8 {\n    let g = |x: i8| -> i8 {\n        let _y = x;\n    ^};\n    g(1)\n"
                        + "}"),
                Arguments.of("a closure given by its use",
                        "fn f() -> i8 {\n    let g: fn(i8) -> i8 = |x| {\n        let _y = x;\n    ^};\n"
                        + "    g(1)\n}"),
                Arguments.of("a block in place of the last value",
                        "fn f() -> i8 {\n    {\n        let _a = 1;\n    }\n^}"));
    }

    /**
     * Asserts that there is one error, the missing return, at the marked place.
     *
     * @param name the case
     * @param marked the source with its mark
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("missing")
    @DisplayName("a missing result is marked once, at the closing brace")
    void marksTheBrace(@NotNull final String name, @NotNull final String marked) {
        final CheckSupport.Outcome outcome = run(marked);

        assertThat(errors(outcome)).containsExactly(at("XINI2325", marked));
        assertThat(outcome.first("XINI2325").message()).isEqualTo("missing return statement");
    }

    /**
     * Returns the functions with one wrong part, each with its mark.
     *
     * @return one row for each function
     */
    @NotNull
    static Stream<Arguments> wrong() {
        return Stream.of(
                Arguments.of("a wrong last expression", "fn f() -> i8 {\n    let s = \"a\";\n    ^s\n}"),
                Arguments.of("a wrong written value", "fn f() -> i8 {\n    let _a = 1;\n    ^\"a\"\n}"),
                Arguments.of("a wrong value of a branch",
                        "fn f(c: bool) -> i8 {\n    let s = \"a\";\n    if c {\n        ^s\n    } else {\n"
                        + "        1\n    }\n}"),
                Arguments.of("a call that gives nothing",
                        "fn g() {\n}\nfn f() -> i8 {\n    let _a = 1;\n    ^g()\n}"),
                Arguments.of("a block that is not the result",
                        "fn f() -> i8 {\n    let a: i8 = {\n    ^};\n    a\n}"));
    }

    /**
     * Asserts that there is one mismatch, at the marked place.
     *
     * @param name the case
     * @param marked the source with its mark
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("wrong")
    @DisplayName("a wrong part is marked alone")
    void marksTheWrongPart(@NotNull final String name, @NotNull final String marked) {
        assertThat(errors(run(marked))).containsExactly(at("XINI2301", marked));
    }

    /**
     * Returns bodies whose last expression could not be read.
     *
     * @return one row for each function
     */
    @NotNull
    static Stream<Arguments> unread() {
        return Stream.of(
                Arguments.of("a broken cast", "fn f(n: double) -> int {\n    n as int\n}"),
                Arguments.of("a broken cast in a branch",
                        "fn f(c: bool, n: double) -> int {\n    if c {\n        n as int\n    } else {\n"
                        + "        1\n    }\n}"),
                Arguments.of("an operator without its operand", "fn f() -> i8 {\n    1 +\n}"),
                Arguments.of("an unfinished statement", "fn f() -> i8 {\n    let a =\n}"));
    }

    /**
     * Asserts that a body that the parser could not read is not said to miss its result.
     *
     * @param name the case
     * @param source the source
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("unread")
    @DisplayName("a body that was not read misses no result")
    void addsNothingToSyntaxErrors(@NotNull final String name, @NotNull final String source) {
        assertThat(errors(run(source))).noneMatch(error -> error.startsWith("XINI2325"));
    }

    /**
     * Returns functions that are complete.
     *
     * @return one row for each function
     */
    @NotNull
    static Stream<Arguments> complete() {
        return Stream.of(
                Arguments.of("a last value", "fn f() -> i8 {\n    1\n}"),
                Arguments.of("a last return", "fn f() -> i8 {\n    return 1;\n}"),
                Arguments.of("branches that both leave",
                        "fn f(c: bool) -> i8 {\n    if c {\n        return 1;\n    } else {\n"
                        + "        return 2;\n    }\n}"),
                Arguments.of("arms that all leave",
                        "fn f(n: int) -> i8 {\n    match n {\n        1 => { return 1; }\n"
                        + "        _ => { return 2; }\n    }\n}"),
                Arguments.of("no result", "fn f(c: bool) {\n    if c {\n    }\n}"));
    }

    /**
     * Asserts that a complete function has no error.
     *
     * @param name the case
     * @param source the source
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("complete")
    @DisplayName("a complete function has no error")
    void acceptsCompleteFunctions(@NotNull final String name, @NotNull final String source) {
        assertThat(errors(run(source))).isEmpty();
    }

    /**
     * Returns bodies without their result and the changes offered for each, as the source that they produce.
     *
     * @return one row for each case
     */
    @NotNull
    static Stream<Arguments> fixes() {
        return Stream.of(
                offers("i8", "", "return 0; "), offers("u64", "", "return 0; "), offers("long", "", "return 0; "),
                offers("double", "", "return 0.0; "), offers("float", "", "return 0.0; "),
                offers("bool", "", "return false; "), offers("string", "", "return \"\"; "),
                offers("duration", "", "return 0s; "), offers("size", "", "return 0B; "),
                offers("int?", "", "return None; "), offers("List<int>", "", "return []; "),
                offers("char", "", "return todo(); "), offers("Map<string, int>", "", "return todo(); "),
                offers("(int, int)", "", "return todo(); "));
    }

    /**
     * Returns one row of {@link #fixes()}.
     *
     * @param type result type
     * @param body statements of the function
     * @param inserted text that the change inserts before the brace
     * @return the row
     */
    @NotNull
    private static Arguments offers(@NotNull final String type, @NotNull final String body,
                                    @NotNull final String inserted) {
        return Arguments.of(type, body, inserted);
    }

    /**
     * Asserts that the made-up value is the offered one and that the changed source has no error.
     *
     * @param type result type
     * @param body statements of the function
     * @param inserted text that the change inserts
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixes")
    @DisplayName("the added return has a value of the type")
    void addsAReturnThatChecks(@NotNull final String type, @NotNull final String body,
                               @NotNull final String inserted) {
        final String source = HEADER + "fn f() -> " + type + " {" + body + "}\n}\n";

        final Suggestion fix = onlyFix(source, "Add 'return' statement");

        assertThat(fix.edits()).singleElement().extracting(TextEdit::replacement).isEqualTo(inserted);
        assertThat(errors(CheckSupport.run(apply(source, fix), "f"))).isEmpty();
    }

    /**
     * Asserts that a last statement with a value of the type can be returned.
     */
    @Test
    @DisplayName("a value followed by a semicolon can be returned")
    void offersTheValueOfTheLastStatement() {
        for (final String body : List.of("1;", "let a: i8 = 1;\n    a;", "let a: i8 = 1;\n    (a);")) {
            final String source = HEADER + "fn f() -> i8 {\n    " + body + "\n}\n}\n";

            final String changed = apply(source, onlyFix(source, "Return this value"));

            assertThat(changed).contains("return ");
            assertThat(errors(CheckSupport.run(changed, "f"))).as(body).isEmpty();
        }
        final String other = HEADER + "fn f() -> i8 {\n    \"a\";\n}\n}\n";
        assertThat(titles(other)).containsExactly("Add 'return' statement");
    }

    /**
     * Asserts that a name of the file is not used as if it were the library.
     */
    @Test
    @DisplayName("an own todo is not called")
    void leavesOutAShadowedTodo() {
        assertThat(titles("#xini 1.1\n#scripts allow\nscript {\nfn todo() {}\nfn f() -> char {}\n}\n")).isEmpty();
    }

    /**
     * Returns the titles of the changes of the missing return of a source.
     *
     * @param source the source
     * @return the titles
     */
    @NotNull
    private static List<String> titles(@NotNull final String source) {
        return CheckSupport.run(source, "f").first("XINI2325").suggestions().stream()
                .map(suggestion -> suggestion.message().toPlainString()).toList();
    }

    /**
     * Returns one change of the missing return of a source.
     *
     * @param source the source
     * @param title title of the change
     * @return the change
     */
    @NotNull
    private static Suggestion onlyFix(@NotNull final String source, @NotNull final String title) {
        return CheckSupport.run(source, "f").first("XINI2325").suggestions().stream()
                .filter(suggestion -> suggestion.message().toPlainString().equals(title)).findFirst().orElseThrow();
    }

    /**
     * Applies a change that inserts one text.
     *
     * @param source the source
     * @param fix the change
     * @return the changed source
     */
    @NotNull
    private static String apply(@NotNull final String source, @NotNull final Suggestion fix) {
        final TextEdit edit = fix.edits().getFirst();
        return new StringBuilder(source).insert(edit.span().start(), edit.replacement()).toString();
    }

    /**
     * Checks the function {@code f} of a script.
     *
     * @param marked the items, with or without the mark
     * @return the outcome
     */
    @NotNull
    private static CheckSupport.Outcome run(@NotNull final String marked) {
        return CheckSupport.run(HEADER + marked.replace("^", "") + "\n}\n", "f");
    }

    /**
     * Lists the errors of an outcome as code, line and column.
     *
     * @param outcome the outcome
     * @return the errors
     */
    @NotNull
    private static List<String> errors(@NotNull final CheckSupport.Outcome outcome) {
        final List<String> errors = new ArrayList<>();
        for (final CheckSupport.Reported reported : outcome.diagnostics()) {
            if (!reported.severity().equals("WARNING")) {
                errors.add(reported.code() + " " + reported.line() + ":" + reported.column());
            }
        }
        return errors;
    }

    /**
     * Returns a code at the marked place, as {@link #errors} writes it.
     *
     * @param code the code
     * @param marked the items with the mark
     * @return the entry
     */
    @NotNull
    private static String at(@NotNull final String code, @NotNull final String marked) {
        final String before = HEADER + marked.substring(0, marked.indexOf('^'));
        final int line = (int) before.chars().filter(unit -> unit == '\n').count() + 1;
        return code + " " + line + ":" + (before.length() - before.lastIndexOf('\n'));
    }
}
