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
package de.splatgames.aether.xini.lsp.hint;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins where an editor shows parameter names, types and base units, and where it shows nothing.
 *
 * <p>A text is compared with its hints written into it as {@code «label»}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniInlayHintsTest {

    /**
     * The start of every document.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Declarations that the script tests use.
     */
    private static final String ITEMS = """
            unit Ticks { t = 1, sec = 20t, minute = 60sec }
            script {
                enum Mode { Fast, Slow(int) }
                struct Point { x: int, y: int }
                impl Point {
                    fn at(x: int, y: int) -> Point { Point { x: x, y: y } }
                    fn moved(self, right: int, down: int) -> Point { Point { x: self.x + right, y: self.y + down } }
                    fn grown(self, by: int) -> Point { Point { x: self.x * by, y: self.y * by } }
                }
                fn spawn(count: int, loud: bool) -> int { if loud { count } else { 0 } }
                fn twice(value: int) -> int { value * 2 }
                fn wait(max_count: int, delay: Ticks) -> int { max_count }
                fn label(name: string, size: float) -> string { name }
                fn maybe(n: int) -> int? { Some(n) }
            }
            """;

    /**
     * Everything switched on.
     */
    private static final Map<String, String> ALL = Map.of("xini.inlayHints.parameterNames", "all",
            "xini.inlayHints.types", "true", "xini.inlayHints.units", "true");

    @Test
    @DisplayName("literal arguments of a call show the names of the parameters")
    void literalArguments() {
        assertHints("a = ${ spawn(«count:»3, «loud:»true) }");
        assertHints("a = ${ label(«name:»\"x\", «size:»1.5) }");
        assertHints("a = ${ spawn(«count:»-3, «loud:»(true)) }");
        assertHints("a = ${ wait(«max_count:»3, «delay:»5sec) }");
        assertHints("a = ${ spawn(spawn(«count:»1, «loud:»false), «loud:»true) }");
    }

    @Test
    @DisplayName("an argument that is no literal shows no name by default")
    void onlyLiterals() {
        assertHints("n = 3\na = ${ spawn(n, «loud:»true) }");
        assertHints("n = 3\na = ${ spawn(n + 1, twice(2) > 1) }");
    }

    @Test
    @DisplayName("a function with one parameter shows no name, and neither does a method with one beside self")
    void oneParameter() {
        assertHints("a = ${ twice(2) }");
        assertHints("a = ${ Point { x: 1, y: 2 }.grown(3).x }");
    }

    @Test
    @DisplayName("methods and associated functions show the names without self")
    void methods() {
        assertHints("a = ${ Point::at(«x:»1, «y:»2).moved(«right:»3, «down:»4).x }");
    }

    @Test
    @DisplayName("a function of a section shows its names behind a path, and a bare name that means nothing shows none")
    void sectionFunctions() {
        assertHints("""
                [door]
                fn open(width: int, fast: bool) -> int { width }
                a = ${ open(1, true) }
                b = ${ self.open(«width:»1, «fast:»true) }
                [house]
                c = ${ root.door.open(«width:»1, «fast:»true) }""");
    }

    @Test
    @DisplayName("an imported function shows its names")
    void importedFunction() {
        final String text = "#xini 1\n#scripts allow\n#include 'base.xini'\nscript { use base::shift; }\n"
                + "a = ${ shift(1, 2) + base::shift(3, 4) }\n";
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
            analysis.overlay("file:///w/base.xini", "#xini 1\n#scripts allow\n#module base\n"
                    + "script { pub fn shift(from: int, to: int) -> int { from + to } }\n");
            assertThat(marked(analysis, text, TextRange.of(0, text.length()))).isEqualTo(text
                    .replace("shift(1, 2)", "shift(«from:»1, «to:»2)")
                    .replace("shift(3, 4)", "shift(«from:»3, «to:»4)"));
        }
    }

    @Test
    @DisplayName("built-in functions show no names")
    void builtIns() {
        assertHints("a = ${ clamp(5, 1, 3) }");
    }

    @Test
    @DisplayName("with all arguments, one that already carries the name shows none")
    void allArguments() {
        assertHints(ALL, """
                [s]
                count = 3
                spawn-count = 4
                other = 5
                fn run(count: int, isLoud: bool, max_count: int) -> int {
                    let a = spawn(count, «loud:»count > 1) > spawn(«count:»max_count.min(1), isLoud);
                    wait(max_count, «delay:»5t)
                }
                a = ${ spawn(self.count, «loud:»true) }
                b = ${ spawn(self."spawn-count", «loud:»true) }
                c = ${ spawn(«count:»other, «loud:»true) }""");
    }

    @Test
    @DisplayName("a call with too many arguments, and one that is not closed, show no names")
    void brokenCalls() {
        assertHints("a = ${ spawn(3, true, 4) }");
        assertHints("a = ${ spawn(3, true }\nb = ${ spawn(«count:»3, «loud:»true) }");
        assertHints("a = ${ spawn(, true) }\nb = ${ spawn(«count:»3, «loud:»true) }");
        assertHints("a = ${ missing(3, true) }");
    }

    @Test
    @DisplayName("a let shows the type that its value does not say")
    void letTypes() {
        assertLets("""
                let a«: int» = twice(2);
                let mut b«: int» = a;
                let c«: Point» = Point::at(«x:»1, «y:»2).grown(2);
                let d«: int?» = maybe(1);
                let e«: int» = a + 1;
                let f«: int» = if a > 1 { 1 } else { 2 };
                let g«: string» = label(«name:»"x", «size:»1.5);
                """);
    }

    @Test
    @DisplayName("a let shows no type that is written or plain from the value")
    void plainLets() {
        assertLets("""
                let a: int = twice(2);
                let b = 3;
                let c = -3;
                let d = "x";
                let e = "x ${b}";
                let f = 5sec;
                let g = Point { x: 1, y: 2 };
                let h = Mode::Fast;
                let i = Mode::Slow(3);
                let j = Point::at(«x:»1, «y:»2);
                let k = b > 1 && true;
                let l = !k;
                let m = [1, 2];
                let n = Some(3);
                let o = (1, "x");
                let p = 1 + 2;
                let q = |v: int| v + 1;
                let _ = twice(2);
                """);
    }

    @Test
    @DisplayName("a let whose type is not known or wrong shows none")
    void unknownTypes() {
        assertLets("""
                let a = missing(2);
                let b«: int» = twice(2);
                """);
    }

    @Test
    @DisplayName("with units, a literal shows its amount in base units behind the whole literal")
    void units() {
        final Map<String, String> settings = Map.of("xini.inlayHints.units", "true");
        assertHints(settings, "a: Ticks = 5minute«= 6000 t»");
        assertHints(settings, "a: Ticks = 1minute30sec«= 1800 t»");
        assertHints(settings, "a: Ticks = 40t");
        assertHints(settings, "a: List<Ticks> = [2sec«= 40 t», 1minute1sec«= 1220 t», 3t]");
        assertHints(settings, "a = ${ wait(«max_count:»3, «delay:»2sec«= 40 t») }");
        assertHints("a: Ticks = 5minute");
    }

    @Test
    @DisplayName("every kind can be switched off")
    void switchedOff() {
        final String body = "a = ${ spawn(3, true) }\nscript { fn f() -> int { let a = twice(2); a } }";
        assertHints(Map.of("xini.inlayHints.parameterNames", "off", "xini.inlayHints.types", "false"), body);
        assertHints(Map.of("xini.inlayHints.types", "false"),
                body.replace("(3, true)", "(«count:»3, «loud:»true)"));
        assertHints(Map.of("xini.inlayHints.parameterNames", "off"), body.replace("let a", "let a«: int»"));
    }

    @Test
    @DisplayName("a setting with an unknown value counts as not set")
    void unknownSetting() {
        assertHints(Map.of("xini.inlayHints.parameterNames", "some", "xini.inlayHints.types", "1",
                        "xini.inlayHints.units", "yes"),
                "a: Ticks = 5minute\nb = ${ spawn(«count:»3, «loud:»true) }\n"
                        + "script { fn f() -> int { let a«: int» = twice(2); a } }");
    }

    @Test
    @DisplayName("every part of a file shows the same hints as the whole file")
    void partsAgree() {
        final String text = HEAD + ITEMS + """
                [s]
                time: List<Ticks> = [1minute30sec, 2sec]
                fn run(count: int, loud: bool) -> int {
                    let a = twice(2);
                    let b = spawn(spawn(1, true), Point::at(3,
                        4).x > 1);
                    a + b + self.run(1, false)
                }
                a = ${ wait(3, 1minute30sec) }
                """;
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
            analysis.settings(ALL);
            final List<InlayHint> whole = hints(analysis, TextRange.of(0, text.length()));
            assertThat(whole).hasSize(15);
            final int start = text.indexOf("[s]");
            for (int from = start; from < text.length(); from += 3) {
                for (final int length : new int[]{0, 1, 7, 60}) {
                    final TextRange part = TextRange.of(from, Math.min(text.length(), from + length));
                    assertThat(hints(analysis, part)).as("%s", part).isEqualTo(whole.stream()
                            .filter(hint -> part.start() <= hint.offset() && hint.offset() <= part.end()).toList());
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"let z", "let z =", "let z = ", "let z = spawn(", "let z = spawn(1", "let z = spawn(1,",
            "let z«: int» = twice(2", "z.", "const", "spawn(«count:»1, «loud:»true",
            "if", "if a > 1 {", "return", "\"open"})
    @DisplayName("while a statement is being written, the hints of the other functions and keys stay")
    void incompleteStatement(@NotNull final String written) {
        assertHints("""
                [s]
                fn before() -> int {
                    let a«: int» = twice(2);
                    a + spawn(«count:»1, «loud:»true)
                }
                k = ${ spawn(«count:»3, «loud:»true) }
                fn run() -> int {
                    1
                    %s
                }
                """.formatted(written).stripTrailing());
    }

    @Test
    @DisplayName("an INI file and a text of the library show none")
    void otherDocuments() {
        final String ini = "[s]\na = ${ spawn(3, true) }\n";
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.ini", ini)) {
            assertThat(marked(analysis, ini, TextRange.of(0, ini.length()))).isEqualTo(ini);
        }
        final String library = HEAD + "script { fn f(a: int, b: int) -> int { let c = f(1, 2); c } }\n";
        try (XiniAnalysis analysis = XiniAnalysis.open("xini:clock/time", library)) {
            assertThat(marked(analysis, library, TextRange.of(0, library.length()))).isEqualTo(library);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1\n", "#xini 1\n#scripts deny\n", "#xini 1\n// #scripts allow\n"})
    @DisplayName("a file that does not ask to run its scripts shows the same hints")
    void scriptsThatDoNotRun(@NotNull final String head) {
        final String expected = ITEMS + """
                [door]
                fn open(width: int, fast: bool) -> int {
                    let a«: int» = twice(2);
                    a + spawn(«count:»1, «loud:»true)
                }
                a = ${ self.open(«width:»1, «fast:»true) }
                time: Ticks = 5minute«= 6000 t»
                """;
        final String text = head + expected.replaceAll("«[^»]*»", "");
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
            analysis.settings(Map.of("xini.inlayHints.units", "true"));
            final int start = head.length() + ITEMS.length();
            assertThat(marked(analysis, text, TextRange.of(start, text.length()))).isEqualTo(head + expected);
        }
    }

    @Test
    @DisplayName("a file without scripts shows its amounts, with and without the directive")
    void onlyAmounts() {
        for (final String head : List.of("#xini 1\n", HEAD)) {
            final String text = head + "unit Ticks { t = 1, sec = 20t }\n[s]\ntime: Ticks = 5sec\n";
            try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
                assertThat(marked(analysis, text, TextRange.of(0, text.length()))).isEqualTo(text);
                analysis.settings(Map.of("xini.inlayHints.units", "true"));
                assertThat(marked(analysis, text, TextRange.of(0, text.length())))
                        .isEqualTo(text.replace("5sec", "5sec«= 100 t»"));
            }
        }
    }

    @Test
    @DisplayName("a let shows a type that a reader would not guess from the literals")
    void surprisingTypes() {
        assertLets("""
                let a«: long» = 5sec / 1t;
                let b«: long» = 1 + 2L;
                let c«: double» = 1 + 2.5;
                let d = 1L + 2L;
                let e = 1.5 * 2.5;
                let f = 5sec + 3t;
                let g«: Ticks» = 5sec * 2;
                let h = "a" + "b";
                let i = -(1 + 2);
                let j«: long» = (1 + 2L) * 3L;
                let k«: List<long>» = [1 + 2L];
                """);
    }

    @Test
    @DisplayName("a call with too few arguments shows no names")
    void tooFewArguments() {
        assertHints("a = ${ spawn(3) }\nb = ${ spawn(«count:»3, «loud:»true) }");
        assertHints(ALL, "n = 3\na = ${ spawn(n) }");
    }

    @Test
    @DisplayName("a call of a function, method or section function that is declared twice shows no names")
    void duplicateDeclarations() {
        assertHints("""
                script {
                    fn two(a: int, b: int) -> int { a }
                    fn two(c: int, d: int) -> int { c }
                    impl Point { fn pair(self, a: int, b: int) -> int { a } fn pair(self, c: int, d: int) -> int { c } }
                    impl Point { fn at(c: int, d: int) -> int { c } }
                }
                [door]
                fn open(width: int, fast: bool) -> int { width }
                fn open(size: int, slow: bool) -> int { size }
                fn shut(width: int, fast: bool) -> int { width }
                shut = 3
                fn good(width: int, fast: bool) -> int { width }
                a = ${ two(1, 2) }
                b = ${ Point { x: 1, y: 2 }.pair(1, 2) }
                c = ${ Point::at(1, 2).x }
                d = ${ self.open(1, true) }
                e = ${ self.shut(1, true) }
                f = ${ self.good(«width:»1, «fast:»true) + spawn(«count:»3, «loud:»true) }""");
    }

    @Test
    @DisplayName("a cancelled request ends as cancelled")
    void cancelled() {
        final String text = HEAD + ITEMS + "a = ${ spawn(3, true) }\n";
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
            final CancellationSource source = CancellationSource.create();
            source.cancel();
            assertThatThrownBy(() -> analysis.analysis().inlayHints(analysis.file(),
                    TextRange.of(0, text.length()), source.token())).isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Checks the hints of statements in a function, without settings.
     *
     * @param statements the statements with their hints
     */
    private static void assertLets(@NotNull final String statements) {
        assertHints("script { fn check() {\n" + statements + "} }");
    }

    /**
     * Checks the hints of a text behind the usual declarations, without settings.
     *
     * @param expected the text with its hints
     */
    private static void assertHints(@NotNull final String expected) {
        assertHints(Map.of(), expected);
    }

    /**
     * Checks the hints of a text behind the usual declarations.
     *
     * @param settings the settings of the client
     * @param expected the text with its hints
     */
    private static void assertHints(@NotNull final Map<String, String> settings, @NotNull final String expected) {
        final String head = HEAD + ITEMS;
        final String text = head + expected.replaceAll("«[^»]*»", "") + "\n";
        try (XiniAnalysis analysis = XiniAnalysis.open("file:///w/a.xini", text)) {
            analysis.settings(settings);
            assertThat(marked(analysis, text, TextRange.of(head.length(), text.length())).substring(head.length()))
                    .isEqualTo(expected + "\n");
        }
    }

    /**
     * Writes the hints of a part of a text into the text.
     *
     * @param analysis the open document
     * @param text its text
     * @param range the part
     * @return the text with its hints
     */
    @NotNull
    private static String marked(@NotNull final XiniAnalysis analysis, @NotNull final String text,
                                 @NotNull final TextRange range) {
        final StringBuilder result = new StringBuilder(text);
        for (final InlayHint hint : hints(analysis, range).reversed()) {
            result.insert(hint.offset(), "«" + hint.label() + "»");
        }
        return result.toString();
    }

    /**
     * Asks for the hints of a part of the open document.
     *
     * @param analysis the open document
     * @param range the part
     * @return the hints in the order of the text
     */
    @NotNull
    private static List<InlayHint> hints(@NotNull final XiniAnalysis analysis, @NotNull final TextRange range) {
        return analysis.analysis().inlayHints(analysis.file(), range, Cancellation.none());
    }
}
