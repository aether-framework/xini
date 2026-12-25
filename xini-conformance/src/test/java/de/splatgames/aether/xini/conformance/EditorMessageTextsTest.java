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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sweeps the messages of the editor for what a tooltip and a status bar need of their form.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The messages of the editor")
class EditorMessageTextsTest {

    /**
     * Codes whose suggestions the plugin for IntelliJ IDEA leaves out of the tooltip, because a quick fix below it says
     * the same.
     */
    private static final Set<String> OFFERED =
            Set.of("XINI2201", "XINI2202", "XINI2209", "XINI2310", "XINI2501", "XINI2513");

    /**
     * Files with a value over several lines, whose message shows it.
     */
    private static final List<String> LONG_VALUES = List.of(
            "#xini 1\na: int = [\n  1,\n  2\n]\n",
            "#xini 1\na: int = {\n  b = 1,\n  c = 2\n}\n",
            "#xini 1\na: int = \"\"\"\n  one\n  two\n  \"\"\"\n",
            "#xini 1\nenum E { A, B }\na: E = \"\"\"\n  one\n  two\n  \"\"\"\n",
            "#xini 1\na: duration = \"\"\"\n  one\n  two\n  \"\"\"\n",
            "#xini 1.1\n#scripts allow\na: int = ${ \"\"\"\n  one\n  two\n  \"\"\" }\n",
            "#xini 1.1\n#scripts allow\na: int = ${ let n: List<int> = [\n  1,\n  \"b\"\n]; 1 }\n");

    /**
     * Files with a wrong name for which the editor offers another one.
     */
    private static final List<String> WRONG_NAMES = List.of(
            "script { fn helper() -> int = 1; }\na = ${ helpr() }\n",
            "script { use xini.prelude::mni; }\n",
            "script { fn f(x: Lisst<int>) -> int = 1; }\n",
            "script { enum Kind { Old } }\na: int = ${ let k = Kind::Odl; 1 }\n",
            "script { struct Bag { width: int } }\na: int = ${ Bag { width: 1 }.widht }\n",
            "script { struct Bag { width: int } }\na: int = ${ let b = Bag { widht: 1 }; 1 }\n",
            "a: string = ${ \"x\".trmi() }\n",
            "port = 1\na: int = ${ self.prot }\n");

    @Test
    @DisplayName("break no line, also for a value over several lines")
    void oneLine() throws InterruptedException {
        final ParallelSweep.Findings found = ParallelSweep.run(files(LONG_VALUES), (file, _) -> {
            int shown = 0;
            for (final Diagnostic diagnostic : diagnostics(file)) {
                for (final String text : texts(diagnostic)) {
                    shown++;
                    if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                        return new ParallelSweep.Findings(shown, Map.of(diagnostic.code() + " " + text, file));
                    }
                }
            }
            return new ParallelSweep.Findings(shown, Map.of());
        });
        assertThat(found.leaks()).isEmpty();
        assertThat(found.counted()).isGreaterThan(2000);
    }

    @Test
    @DisplayName("show a value over several lines shortened on one")
    void longValue() {
        assertThat(diagnostics(LONG_VALUES.getFirst())).filteredOn(one -> one.code().id().equals("XINI1102"))
                .extracting(one -> one.message().toPlainString())
                .containsExactly("`[ 1, 2 ]` is a list, but `a` needs `int`");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            ${ None?; loop { } } ~ XINI2309 ~ `?` is not possible here: this body never ends
            ${ "5".parse(); 1 } ~ XINI2304 ~ the type of this expression is not clear; write it, as in `.parse<int>()`
            ${ [].len() } ~ XINI2304 ~ the type of this expression is not clear; put it in a variable with a type first
            ${ [1].map(|x| None); 1 } ~ XINI2304 ~ \
            the type of this expression is not clear; put it in a variable with a type first
            ${ let xs = []; 1 } ~ XINI2304 ~ the type of `xs` is not clear; write it after the name
            ${ let f = |x| 1; 1 } ~ XINI2304 ~ the type of `x` is not clear; write it after the name
            ${ let (a, b) = ([], 1); b } ~ XINI2304 ~ \
            the type of `a` is not clear; declare it with a type first
            ${ let n = 1; n = 2; n } ~ XINI2311 ~ `n` cannot be changed: it is declared without `mut`
            ${ let f = |n: int| { n = 2; n }; 1 } ~ XINI2311 ~ \
            `n` is a parameter and cannot be changed; use a new variable
            ${ for n in [1] { n = 2; } 1 } ~ XINI2311 ~ `n` cannot be changed; use a new variable
            ${ let (n, m) = (1, 2); n = m; n } ~ XINI2311 ~ `n` cannot be changed; use a new variable
            ${ match 1 { n => { n = 2; n } } } ~ XINI2311 ~ `n` cannot be changed; use a new variable
            ${ let xs = [1]; for x in [xs] { x.push(1); } 1 } ~ XINI2311 ~ `x` cannot be changed; use a new variable
            ${ let d: double = 1.5; if d == 0.5 { 1 } else { 2 } } ~ XINI2806 ~ \
            `==` on `double` values is rarely exact
            ${ let d: float = 1.5; if d != 0.5 { 1 } else { 2 } } ~ XINI2806 ~ `!=` on `float` values is rarely exact
            ${ let n: int = { }; n } ~ XINI2301 ~ expected `int`, but this has no value
            ${ if { } { 1 } else { 2 } } ~ XINI2313 ~ expected `bool`, but this has no value
            ${ let u = { }; u(1) } ~ XINI2306 ~ this has no value and is not a function
            ${ let u = { }; match u { 1 => 1, _ => 2 } } ~ XINI2405 ~ expected no value, but this pattern is `int`
            ${ match 1.5 { 1.0 ..= 2.0 => 1, _ => 2 } } ~ XINI2405 ~ expected `double`, but this pattern is a range
            ${ let n: int?? = None; 1 } ~ XINI2320 ~ `??` is not possible after `int`; write `(int?)?`
            """)
    @DisplayName("name the mistake in a script in words that can be followed")
    void scripts(@NotNull final String value, @NotNull final String code, @NotNull final String message) {
        assertThat(messages("a: int = " + value + "\n", code)).as(value).containsExactly(message);
    }

    @Test
    @DisplayName("offer the word mut only where the language has it")
    void mutOnlyWhereItExists() {
        assertThat(notes("a: int = ${ let n = 1; n = 2; n }\n", "XINI2311")).containsExactly("declare it `let mut n`");
        assertThat(notes("a: int = ${ let f = |n: int| { n = 2; n }; 1 }\n", "XINI2311")).isEmpty();
        assertThat(notes("a: int = ${ for n in [1] { n = 2; } 1 }\n", "XINI2311")).isEmpty();
        assertThat(notes("a: int = ${ match 1 { n => { n = 2; n } } }\n", "XINI2311")).isEmpty();
    }

    @Test
    @DisplayName("tell a semicolon that ends a line from one between two statements")
    void semicolons() {
        final String behind = "`;` is not needed here; remove it";
        assertThat(messages("fn f() -> int = 5;\n", "XINI2005")).containsExactly(behind);
        assertThat(messages("fn f() -> int = 5; // five\n", "XINI2005")).containsExactly(behind);
        assertThat(messages("fn f() -> int = 5; /* c /* d */ */ // five\n", "XINI2005")).containsExactly(behind);
        assertThat(messages("fn f() -> int = 5;;\n", "XINI2005")).containsExactly(behind, behind);
        final String between = "`;` is not allowed here; put several statements in `{ }`";
        assertThat(messages("fn f() -> int = 5; 6\n", "XINI2005")).containsExactly(between);
        assertThat(messages("fn f() -> int = 5; /* c */ 6\n", "XINI2005")).containsExactly(between);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            Lisst<int>        | XINI1100 | unknown type `Lisst`           | did you mean `List`?
            Mapp<string, int> | XINI1100 | unknown type `Mapp`            | did you mean `Map`?
            Lisst<Wrong<int>> | XINI1100 | unknown type `Lisst`           | did you mean `List`?
            Wrong<int>        | XINI1100 | unknown type `Wrong`           |
            int<int>          | XINI1101 | `int` takes no types in `<` `>` |
            Own<int>          | XINI1101 | `Own` takes no types in `<` `>` |
            x::Foo<int>       | XINI1100 | unknown type `x::Foo`          | no file named `x` is included by this file
            List<x::Foo<int>> | XINI1100 | unknown type `x::Foo`          | no file named `x` is included by this file
            """)
    @DisplayName("tell an unknown type with types in brackets from a known one")
    void typesInBrackets(@NotNull final String type, @NotNull final String code, @NotNull final String message,
                         @Nullable final String note) {
        for (final String header : List.of("#xini 1\n", "#xini 1.1\n")) {
            final String file = header + "#scripts allow\nscript { struct Own { n: int } }\na: " + type + " = 1\n";
            final List<Diagnostic> found = diagnostics(file).stream()
                    .filter(one -> one.message().toPlainString().equals(message)).toList();
            assertThat(found).as("%s %s", file, diagnostics(file)).singleElement().satisfies(one -> {
                assertThat(one.code().id()).isEqualTo(code);
                assertThat(one.notes()).extracting(item -> item.message().toPlainString())
                        .isEqualTo(note == null ? List.of() : List.of(note));
            });
        }
    }

    @Test
    @DisplayName("have a quick fix for each name they suggest where the tooltip leaves the suggestion out")
    void suggestions() throws InterruptedException {
        final List<String> wrong = WRONG_NAMES.stream().map(text -> "#xini 1.1\n#scripts allow\n" + text).toList();
        final ParallelSweep.Findings found = ParallelSweep.run(files(wrong), (file, _) -> {
            try (EditorHost host = EditorHost.open("file:///input.xini", file)) {
                int suggested = 0;
                for (final FileDiagnostic item : host.diagnostics()) {
                    final String code = item.diagnostic().code().id();
                    final String name = OFFERED.contains(code) ? suggested(item.diagnostic()) : null;
                    if (name == null) {
                        continue;
                    }
                    suggested++;
                    final int start = item.diagnostic().anchorSpan().start();
                    if (host.actions(TextRange.of(start, start), Set.of()).stream().noneMatch(action ->
                            action.title().contains("'" + name + "'"))) {
                        return new ParallelSweep.Findings(suggested,
                                Map.of(code + " " + item.diagnostic().message().toPlainString() + " " + name, file));
                    }
                }
                return new ParallelSweep.Findings(suggested, Map.of());
            }
        });
        assertThat(found.leaks()).isEmpty();
        assertThat(found.counted()).isGreaterThanOrEqualTo(wrong.size());
    }

    @Test
    @DisplayName("have a quick fix for a name that a module of another file does not have")
    void suggestionInAModule(@NotNull @TempDir final Path folder) {
        final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\nscript { use app.lib::helpr; }\n";
        try (EditorServer server = EditorServer.open(folder)) {
            server.show("lib.xini", "#xini 1\n#module app.lib\n#scripts allow\n"
                    + "script { pub fn helper(x: int) -> int = x; }\n");
            server.show("input.xini", text);
            assertThat(server.messages("input.xini", "XINI2201")).extracting(EditorServer.Message::text)
                    .contains("cannot resolve name `helpr` in module `app.lib`");
            assertThat(server.quickFixes("input.xini", text)).extracting(EditorServer.Action::title)
                    .contains("Change to 'helper'");
        }
    }

    @Test
    @DisplayName("name a call that a module cannot resolve like Java, and offer to create the function there")
    void callInAModule(@NotNull @TempDir final Path folder) {
        final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\na: int = ${ app.lib::levy(5) }\n";
        try (EditorServer server = EditorServer.open(folder)) {
            server.show("lib.xini", "#xini 1\n#module app.lib\n#scripts allow\n"
                    + "script { pub fn helper(x: int) -> int = x; }\n");
            server.show("input.xini", text);
            assertThat(server.messages("input.xini", "XINI2201")).extracting(EditorServer.Message::text)
                    .singleElement().asString().startsWith("cannot resolve function `levy` in module `app.lib`");
            assertThat(server.quickFixes("input.xini", text)).extracting(EditorServer.Action::title)
                    .contains("Create function 'levy' in module 'app.lib'");
        }
    }

    /**
     * Returns the messages of one code in a file whose scripts run.
     *
     * @param body the lines behind the header
     * @param code the code
     * @return the messages in source order
     */
    @NotNull
    @Unmodifiable
    private static List<String> messages(@NotNull final String body, @NotNull final String code) {
        return diagnostics("#xini 1.1\n#scripts allow\n" + body).stream().filter(one -> one.code().id().equals(code))
                .map(one -> one.message().toPlainString()).toList();
    }

    /**
     * Returns the notes of one code in a file whose scripts run.
     *
     * @param body the lines behind the header
     * @param code the code
     * @return the texts of the notes
     */
    @NotNull
    @Unmodifiable
    private static List<String> notes(@NotNull final String body, @NotNull final String code) {
        return diagnostics("#xini 1.1\n#scripts allow\n" + body).stream().filter(one -> one.code().id().equals(code))
                .flatMap(one -> one.notes().stream()).map(note -> note.message().toPlainString()).toList();
    }

    /**
     * Returns the name that a diagnostic suggests in words.
     *
     * @param diagnostic the diagnostic
     * @return the name, or {@code null} when it suggests none
     */
    @Nullable
    private static String suggested(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(note -> note.message().toPlainString())
                .filter(text -> text.startsWith("did you mean `"))
                .map(text -> text.substring(14, text.indexOf('`', 14)))
                .findFirst().orElse(null);
    }

    /**
     * Returns every text of a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return its message and the texts of its labels and notes
     */
    @NotNull
    @Unmodifiable
    private static List<String> texts(@NotNull final Diagnostic diagnostic) {
        final List<String> texts = new ArrayList<>(List.of(diagnostic.message().toPlainString()));
        for (final Label label : diagnostic.labels()) {
            if (label.message() != null) {
                texts.add(Objects.requireNonNull(label.message(), "message").toPlainString());
            }
        }
        for (final Note note : diagnostic.notes()) {
            texts.add(note.message().toPlainString());
        }
        return List.copyOf(texts);
    }

    /**
     * Returns the diagnostics that the editor shows for a file.
     *
     * @param text the text of the file
     * @return the diagnostics
     */
    @NotNull
    @Unmodifiable
    private static List<Diagnostic> diagnostics(@NotNull final String text) {
        try (EditorHost host = EditorHost.open("file:///input.xini", text)) {
            return host.diagnostics().stream().map(FileDiagnostic::diagnostic).toList();
        }
    }

    /**
     * Returns some files and every file of the conformance cases that is written in the language.
     *
     * @param first the first files
     * @return the texts of the files
     */
    @NotNull
    @Unmodifiable
    private static List<String> files(@NotNull final List<String> first) {
        return Stream.concat(first.stream(), CorpusInputs.every(ConformanceLayout.resolved()).stream()
                .filter(input -> input.rootName().endsWith(".xini"))
                .map(input -> new String(Objects.requireNonNull(input.files().get(input.rootName()), "root"),
                        StandardCharsets.UTF_8))).toList();
    }
}
