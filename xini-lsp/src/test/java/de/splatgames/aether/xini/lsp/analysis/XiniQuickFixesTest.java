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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests which quick fixes a file offers and what the action for the whole file unites.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class XiniQuickFixesTest {

    /**
     * The document that asks.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The module beside it.
     */
    private static final String MODULE = "file:///w/lib.xini";

    /**
     * Start of a file with scripts.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    @Test
    @DisplayName("two uses of one name that is not imported add one import")
    void oneImport() {
        final String text = HEAD + "#include 'lib.xini'\na = ${ helper(1) }\nb = ${ helper(2) }\n";
        final MapFileLoader files = new MapFileLoader()
                .put(MODULE, HEAD + "#module app.lib\nscript { pub fn helper(n: int) -> int = n; }\n");
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), files)) {
            assertThat(applied(open, text)).isEqualTo(HEAD
                    + "#include 'lib.xini'\n\nscript {\n    use app.lib::helper;\n}\n\n"
                    + "a = ${ helper(1) }\nb = ${ helper(2) }\n");
        }
    }

    @Test
    @DisplayName("a place with a certain and an uncertain mistake keeps the uncertain one")
    void onePlace() {
        final String text = HEAD + "script { fn wide(x: long) -> long = x; }\nn: int = 3\n"
                + "a = ${ let extra = wide(self.n); 1 }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(applied(open, text)).isEqualTo(text.replace("(self.n)", "(self.n.to<long>())"));
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("nothing is offered where there is no single right answer")
    @ValueSource(strings = {
            "a = ${ let mut n = 1; n = 2; 1 }\n",
            "dir = \"it's C:\\data\"\n",
            "script {\n fn todo() -> int = 1;\n enum M { A, B }\n fn f(m: M) -> int = match m { M::A => 1 };\n}\n"
                    + "a = ${ f(M::A) + todo() }\n",
            "script { fn f(s: string) -> int = match s { \"a\" => 1 }; }\na = ${ f(\"a\") }\n"})
    void nothing(@NotNull final String body) {
        final String text = "#xini 1.1\n#scripts allow\n" + body;
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.NONE)).isNotEmpty();
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title).isEmpty();
            assertThat(actions(open, text, Set.of(CodeActionKind.SOURCE_FIX_ALL))).isEmpty();
        }
    }

    @ParameterizedTest
    @DisplayName("let mut is offered for a changing method only where the changed line then loads")
    @ValueSource(strings = {
            "let xs = [1]; xs.push(\"a\"); 1", "let xs = [1]; xs.push(); 1", "let xs = [1]; xs.push(2, 3); 1",
            "let xs = [1]; xs.insert(\"a\", 2); 1"})
    void noMutForWrongArguments(@NotNull final String body) {
        final String text = HEAD + "a = ${ " + body + " }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.NONE)).isNotEmpty();
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .doesNotContain("Declare with 'let mut'");
        }
    }

    @ParameterizedTest
    @DisplayName("let mut stays offered for a changing method that fits")
    @ValueSource(strings = {"let xs = [1]; xs.push(2); 1", "let xs = []; xs.push(2); 1"})
    void mutForMethods(@NotNull final String body) {
        final String text = HEAD + "a = ${ " + body + " }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .contains("Declare with 'let mut'");
        }
    }

    @ParameterizedTest
    @DisplayName("a cast is rewritten as a conversion where the operand is known and the result loads")
    @ValueSource(strings = {
            "fn f(n: double) -> int { n as int } | n.to<int>()",
            "fn f(n: int) -> string { n as string } | n.to_string()",
            "fn f(a: int, b: int) -> double { a + b as double } | (a + b).to<double>()"})
    void conversion(@NotNull final String written) {
        final String[] parts = written.split(" \\| ");
        final String text = HEAD + "script { " + parts[0] + " }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .anyMatch(title -> title.startsWith("Convert with"));
        }
    }

    @ParameterizedTest
    @DisplayName("a cast is not rewritten where the conversion does not exist or does not fit")
    @ValueSource(strings = {
            "script { fn f(t: string) -> int { t as int } }",
            "script { fn f(b: bool) -> int { b as int } }",
            "unit Price: long { ct = 1 }\nscript { fn f(p: Price) -> int { p as int } }",
            "script { fn f() -> int { missing as int } }",
            "script { fn f(n: double) -> string { n as int } }"})
    void noConversion(@NotNull final String body) {
        final String text = HEAD + body + "\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(open.analysis().diagnostics(open.file(), Cancellation.NONE)).isNotEmpty();
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .noneMatch(title -> title.startsWith("Convert with"));
        }
    }

    @Test
    @DisplayName("one request proves a bounded number of casts")
    void boundedConversions() {
        final String functions = IntStream.range(0, 20)
                .mapToObj(index -> "    fn f" + index + "(n: double) -> int { n as int }\n")
                .collect(Collectors.joining());
        final String text = HEAD + "script {\n" + functions + "}\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            final List<String> first = actions(open, text, Set.of()).stream().map(CodeAction::title)
                    .filter(title -> title.startsWith("Convert with")).toList();
            assertThat(first).hasSizeBetween(1, ProofTime.MAX_PROOFS);
            // what is checked costs nothing the next time, so the next request reaches further
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .filteredOn(title -> title.startsWith("Convert with")).hasSizeGreaterThan(first.size());
        }
    }

    @Test
    @DisplayName("a cast in a computed value is rewritten too")
    void conversionInValue() {
        final String text = HEAD + "n: double = 1.5\na = ${ self.n as int }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .contains("Convert with '.to<int>()'");
        }
    }

    @Test
    @DisplayName("a plain INI file has no quick fixes")
    void ini() {
        final String text = "[server]\nhost = \"C:\\data\"\nport 80\nyes = on\n";
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/plain.ini", text)) {
            assertThat(actions(open, text, Set.of())).isEmpty();
        }
    }

    @Test
    @DisplayName("a request that is no longer wanted stops")
    void cancelled() {
        final String text = HEAD + "a = ${ let n = 1; n = 2; n }\n";
        try (CancellationSource source = CancellationSource.create();
             XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(source.cancel()).isTrue();
            assertThatThrownBy(() -> open.analysis().codeActions(CodeActionRequest.of(open.file(),
                    TextRange.of(0, text.length())), source.token())).isInstanceOf(CancelledException.class);
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .containsExactly("Declare with 'let mut'");
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("a script word after a dot is offered in quotes")
    @ValueSource(strings = {"self.on", "self.type", "self.in", "root.db.use", "root.a.on", "self.match",
            "root.\"match\".on", "self.null", "self.new"})
    void quotedSegment(@NotNull final String path) {
        final String text = HEAD + "a = ${ " + path + " }\n";
        final int word = text.lastIndexOf(path.substring(path.lastIndexOf('.') + 1));
        final String spelling = path.substring(path.lastIndexOf('.') + 1);
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            final List<CodeAction> offered = actions(open, text, Set.of()).stream()
                    .filter(action -> action.title().equals("Change to '\"" + spelling + "\"'"))
                    .toList();
            assertThat(offered).hasSize(1);
            final TextReplacement edit = offered.getFirst().edit().edits(open.file()).getFirst();
            assertThat(edit.range()).isEqualTo(TextRange.of(word, word + spelling.length()));
            assertThat(edit.newText()).isEqualTo("\"" + spelling + "\"");
        }
    }

    @Test
    @DisplayName("a script word after a dot of a value is not offered in quotes")
    void quotedSegmentOfAValue() {
        final String text = HEAD + "a = ${ let x = 1; x.await }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .noneMatch(title -> title.startsWith("Change to"));
        }
    }

    /**
     * Returns functions without their result and the file that the added return gives.
     *
     * @return one row for each layout
     */
    @NotNull
    static Stream<Arguments> missingReturns() {
        return Stream.of(
                Arguments.of("brace on its own line",
                        "script {\n  fn f() -> int {\n    let _a = 1;\n  }\n}\n",
                        "script {\n  fn f() -> int {\n    let _a = 1;\n    return 0;\n  }\n}\n", "0"),
                Arguments.of("empty body on one line", "script {\n    fn f() -> string {}\n}\n",
                        "script {\n    fn f() -> string {\n        return \"\";\n    }\n}\n", "\"\""),
                Arguments.of("statements on the line of the brace", "script {\n    fn f() -> bool { let _a = 1; }\n}\n",
                        "script {\n    fn f() -> bool { let _a = 1;\n        return false;\n    }\n}\n", "false"),
                Arguments.of("tabs and CRLF", "script {\r\n\tfn f() -> char {\r\n\t}\r\n}\r\n",
                        "script {\r\n\tfn f() -> char {\r\n\t\treturn todo();\r\n\t}\r\n}\r\n", "todo()"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("missingReturns")
    @DisplayName("the added return is laid out as the file is, and its kind names the made-up value")
    void addsAReturn(@NotNull final String name, @NotNull final String body, @NotNull final String expected,
                     @NotNull final String value) {
        final String text = HEAD + body;
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            final CodeAction action = actions(open, text, Set.of()).stream()
                    .filter(one -> one.title().equals("Add 'return' statement")).findFirst().orElseThrow();
            assertThat(action.isPreferred()).isFalse();
            assertThat(actions(open, text, Set.of(CodeActionKind.SOURCE_FIX_ALL))).isEmpty();
            final List<TextReplacement> edits = action.edit().edits(open.file());
            assertThat(edits).hasSize(1);
            final TextReplacement edit = edits.getFirst();
            final String changed = new StringBuilder(text)
                    .replace(edit.range().start(), edit.range().end(), edit.newText()).toString();
            assertThat(changed).isEqualTo(HEAD + expected);
            final String[] kind = action.kind().toString().split("\\.");
            final int start = Integer.parseInt(kind[kind.length - 2]);
            assertThat(action.kind()).isEqualTo(ValueSelection.kind(start, value.length()));
            assertThat(changed.substring(start, start + value.length())).isEqualTo(value);
        }
    }

    @Test
    @DisplayName("the value of the last statement is offered to be returned")
    void returnsTheLastValue() {
        final String text = HEAD + "script {\n    fn f() -> int {\n        1;\n    }\n}\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            assertThat(actions(open, text, Set.of())).extracting(CodeAction::title)
                    .containsSubsequence("Return this value", "Add 'return' statement");
        }
    }

    @ParameterizedTest
    @DisplayName("the first todo() that a created part writes is named for selection")
    @ValueSource(strings = {
            "script {\r\n    fn f() -> int {\r\n        total + 1\r\n    }\r\n}\r\n",
            "script { fn f() -> int { count } }\n", "a = ${ missing + 1 }\n",
            "script { fn f(a: int, b: int) -> int { a + b } }\nx = ${ f() }\n",
            "script { struct P { w: int } }\na: int = ${ let p = P { w: 1 }; p.h + p.w }\n",
            "script { enum M { Fast } fn f(m: M) -> int { match m { M::Fast => 1 } }\n"
                    + "fn g() -> M { M::Slow } }\n",
            "script { fn f(n: int) -> int {\n    if n > 0 {\n        if n > 1 {\n            total = 1;\n"
                    + "        } else {\n            total = 2;\n        }\n    }\n    total\n} }\n"})
    void selectsTheTodo(@NotNull final String body) {
        // a missing field is named as such only since the second version
        final String text = HEAD.replace("#xini 1", "#xini 1.1") + body;
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            final List<CodeAction> writing = actions(open, text, Set.of()).stream()
                    .filter(action -> action.edit().edits(open.file()).stream()
                            .anyMatch(edit -> edit.newText().contains("todo()")))
                    .toList();
            assertThat(writing).isNotEmpty();
            for (final CodeAction action : writing) {
                final StringBuilder changed = new StringBuilder(text);
                for (final TextReplacement edit : action.edit().edits(open.file()).reversed()) {
                    changed.replace(edit.range().start(), edit.range().end(), edit.newText());
                }
                final String[] kind = action.kind().toString().split("\\.");
                assertThat(kind).as(action.title()).contains("select");
                final int start = Integer.parseInt(kind[kind.length - 2]);
                assertThat(changed.substring(start, start + 6)).as(action.title()).isEqualTo("todo()");
            }
        }
    }

    /**
     * Asks for the actions of the whole file.
     *
     * @param open the open document
     * @param text its text
     * @param only the kinds to ask for
     * @return the actions
     */
    @NotNull
    private static List<CodeAction> actions(@NotNull final XiniAnalysis open, @NotNull final String text,
                                            @NotNull final Set<CodeActionKind> only) {
        return open.analysis().codeActions(CodeActionRequest.of(open.file(), TextRange.of(0, text.length()))
                .withOnly(only), Cancellation.NONE);
    }

    /**
     * Applies the action for the whole file.
     *
     * @param open the open document
     * @param text its text
     * @return the changed text
     */
    @NotNull
    private static String applied(@NotNull final XiniAnalysis open, @NotNull final String text) {
        final List<CodeAction> actions = actions(open, text, Set.of(CodeActionKind.SOURCE_FIX_ALL));
        assertThat(actions).hasSize(1);
        assertThat(actions.getFirst().edit().files()).containsExactly(open.file());
        final StringBuilder changed = new StringBuilder(text);
        for (final TextReplacement edit : actions.getFirst().edit().edits(open.file()).reversed()) {
            changed.replace(edit.range().start(), edit.range().end(), edit.newText());
        }
        return changed.toString();
    }
}
