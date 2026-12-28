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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the answers on symbols, directives, {@code override}, module names of annotations, built-in units,
 * {@code @allow} and wildcards.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class DirectiveSitesTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The other file of the fixtures.
     */
    private static final String OTHER = "file:///w/b.xini";

    /**
     * Why a kind of site has no hover.
     */
    private static final Map<Class<?>, String> NO_HOVER = Map.of(
            Site.CallName.class, "only a declared function or check has one; a call that nothing resolves has none");

    /**
     * Why a kind of site has no definition.
     */
    private static final Map<Class<?>, String> NO_DEFINITION = Map.of(
            Site.KeyValue.class, "a written value names nothing",
            Site.ItemName.class, "the name is the definition",
            Site.CallName.class, "the name is the definition",
            Site.HeaderName.class, "the name is the definition",
            Site.Wildcard.class, "it names nothing",
            Site.DirectiveWord.class, "the standard library declares no directives",
            Site.AllowAttribute.class, "the standard library declares no attributes");

    /**
     * One file that holds every kind of site, with a second file below it.
     */
    private static final String EVERYTHING = """
            #xini 1.1
            #module shop.main
            #scripts allow
            #define FAST
            #include 'b.xini'
            #ifdef FAST
            fast = ${FAST}
            #endif
            unit Ticks { t = 1, sec = 20t }
            script {
                use shop.base::twice
                enum Mode { Slow, Fast }
                struct Point { x: int }
                impl Point { fn far(self) -> bool = self.x > 9 }
                @allow("unused")
                fn pick(p: Point, m: Mode) -> int { let _ = m; let n = p.x; if p.far() { n } else { max(n, 1) } }
            }
            a: shop.base::Wait = 2w
            b: Ticks = 2sec
            c: duration = 5min
            override port = 2
            s = ${ port + twice(1) + pick(Point { x: 1 }, Mode::Slow) }
            [db]
            host = "h"
            [db]
            name = "n"
            [other]
            t = ${ root.db.host }
            fn half(x: int) -> int = ${ x / 2 }
            v = 1
            mut fn set() { self.v = 2; }
            """;

    /**
     * The file below {@link #EVERYTHING}.
     */
    private static final String BASE = """
            #xini 1.1
            #module shop.base
            #scripts allow
            pub unit Wait { w = 1 }
            script { pub fn twice(x: int) -> int = x * 2 }
            port = 1
            """;

    @ParameterizedTest
    @DisplayName("a symbol shows its value and goes to its directive wherever it is read")
    @ValueSource(strings = {"#ifdef |FAST\nk = 1\n#endif\n", "#ifndef |FAST\n#endif\n", "#if |FAST\n#endif\n",
            "#if defined(|FAST)\n#endif\n", "#if false\n#elif |FAST\n#endif\n", "#if !(|FAST && true)\n#endif\n",
            "k = ${|FAST}\n", "#undef |FAST\n",
            "#ifdef |FAST\n#endif\n#undef FAST\n#define FAST 2\n"})
    void symbolUse(@NotNull final String lines) {
        try (Fixture fixture = Fixture.of("#xini 1\n#define FAST\n" + lines)) {
            assertThat(fixture.hover()).isEqualTo("```xini\nFAST: bool = true\n```\n\n*a.xini, line 2*");
            assertThat(fixture.targets()).containsExactly("a.xini 16-20");
        }
    }

    @ParameterizedTest
    @DisplayName("a symbol in an elifdef branch goes to its directive like one in an ifdef")
    @ValueSource(strings = {"#if false\n#elifdef |FAST\n#endif\n", "#ifdef X\n#elifndef |FAST\n#else\n#endif\n"})
    void symbolUseInElifdef(@NotNull final String lines) {
        try (Fixture fixture = Fixture.of("#xini 1.1\n#define FAST\n" + lines)) {
            assertThat(fixture.hover()).isEqualTo("```xini\nFAST: bool = true\n```\n\n*a.xini, line 2*");
            assertThat(fixture.targets()).containsExactly("a.xini 18-22");
        }
    }

    @Test
    @DisplayName("a symbol of the host or the language says so and has no definition")
    void symbolWithoutDirective() {
        try (Fixture fixture = Fixture.of("#xini 1\n#ifdef |DEBUG\n#endif\n")) {
            fixture.analysis().settings(Map.of("xini.symbols.DEBUG", "true"));
            assertThat(fixture.hover()).isEqualTo("```xini\nDEBUG: bool = true\n```\n\n---\n\nSet by the host.");
            assertThat(fixture.targets()).isEmpty();
        }
        try (Fixture fixture = Fixture.of("#xini 1\n#if |xini.version >= 1\n#endif\n")) {
            assertThat(fixture.hover()).startsWith("```xini\nxini.version: ").endsWith("\n---\n\nBuilt in.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("a directive wins over a symbol of the host only behind it")
    void directiveOverHost() {
        for (final String text : new String[] {"#xini 1\n#ifdef |DEBUG\n#endif\n#define DEBUG 3\n",
                "#xini 1\n#define DEBUG 3\n#ifdef |DEBUG\n#endif\n"}) {
            try (Fixture fixture = Fixture.of(text)) {
                fixture.analysis().settings(Map.of("xini.symbols.DEBUG", "true"));
                assertThat(fixture.hover()).isEqualTo(text.startsWith("#define", 8)
                        ? "```xini\nDEBUG: long = 3\n```\n\n*a.xini, line 2*"
                        : "```xini\nDEBUG: bool = true\n```\n\n---\n\nSet by the host.");
            }
        }
    }

    @ParameterizedTest
    @DisplayName("a symbol that nothing defines at the place says so")
    @ValueSource(strings = {"#ifdef |FAST\n#endif\n", "#define FAST\n#undef FAST\n#ifdef |FAST\n#endif\n",
            "#ifdef |FAST\n#endif\n#define FAST\n", "#if false\n#define FAST\n#endif\n#ifdef |FAST\n#endif\n",
            "#ifdef |FAST\n#define FAST\n#elif FAST\n#endif\n", "#undef |FAST\n"})
    void undefinedSymbol(@NotNull final String lines) {
        try (Fixture fixture = Fixture.of("#xini 1\n" + lines)) {
            assertThat(fixture.hover()).isEqualTo("```xini\nFAST\n```\n\n---\n\nNot defined here.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("a symbol in a branch that is not taken shows neither value nor definition")
    void inactiveSymbol() {
        try (Fixture fixture = Fixture.of(
                "#xini 1\n#define FAST 7\n#if false\n#ifdef |FAST\n#endif\n#endif\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\nFAST\n```\n\n---\n\nIn a branch that is not taken.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("a symbol that is defined again shows the value in force at the place")
    void redefinedSymbol() {
        final String text = "#xini 1\n#define N 1\n#if N == 1\n#endif\n#undef N\n#define N 2\n#if N == 2\n#endif\n";
        try (Fixture fixture = Fixture.of(text.replace("#if N == 1", "#if |N == 1"))) {
            assertThat(fixture.hover()).isEqualTo("```xini\nN: long = 1\n```\n\n*a.xini, line 2*");
            assertThat(fixture.targets()).containsExactly("a.xini 16-17");
        }
        try (Fixture fixture = Fixture.of(text.replace("#if N == 2", "#if |N == 2"))) {
            assertThat(fixture.hover()).isEqualTo("```xini\nN: long = 2\n```\n\n*a.xini, line 6*");
            assertThat(fixture.targets()).containsExactly("a.xini 55-56");
        }
    }

    @ParameterizedTest
    @DisplayName("the words of a directive explain it")
    @ValueSource(strings = {"|#xini 1\n", "#xini |1\n"})
    void marker(@NotNull final String text) {
        try (Fixture fixture = Fixture.of(text)) {
            assertThat(fixture.hover()).isEqualTo(
                    "```xini\n#xini\n```\n\n---\n\nThe version of the language this file is written in.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("#scripts shows the mode in which the scripts run, #define what it does")
    void directiveWords() {
        for (final String text : new String[] {"#xini 1\n|#scripts deny\n", "#xini 1\n#scripts |deny\n"}) {
            try (Fixture fixture = Fixture.of(text)) {
                assertThat(fixture.hover())
                        .isEqualTo("```xini\n#scripts\n```\n\n---\n\nWhat the scripts of this file ask to do.\n\n"
                                + "**Mode:** `deny`");
            }
        }
        try (Fixture fixture = Fixture.of("#xini 1\n|#define A\n")) {
            assertThat(fixture.hover())
                    .isEqualTo("```xini\n#define\n```\n\n---\n\n"
                            + "Gives a name a value that conditions and values of this file read.");
        }
    }

    @Test
    @DisplayName("a value that only the host sets is shown")
    void hostValueIsShown() {
        final String text = "#xini 1\n#ifdef |API_TOKEN\n#endif\nk = ${API_TOKEN}\n";
        try (Fixture fixture = Fixture.of(text)) {
            fixture.analysis().settings(Map.of("xini.symbols.API_TOKEN", "hunter2abc"));
            assertThat(fixture.hover()).isEqualTo(
                    "```xini\nAPI_TOKEN: string = \"hunter2abc\"\n```\n\n---\n\nSet by the host.");
        }
    }

    @ParameterizedTest
    @DisplayName("a #define whose value is refused defines nothing")
    @ValueSource(strings = {"99999999999999999999999", "foo", "\"\\q\"", "1 2"})
    void refusedDefine(@NotNull final String value) {
        try (Fixture fixture = Fixture.of("#xini 1\n#define N " + value + "\n#define N 2\n#ifdef |N\n#endif\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\nN: long = 2\n```\n\n*a.xini, line 3*");
        }
        try (Fixture fixture = Fixture.of(
                "#xini 1\n#define N " + value + "\n#ifdef |N\n#endif\n#undef N\n#define N 1\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\nN\n```\n\n---\n\nNot defined here.");
        }
    }

    @ParameterizedTest
    @DisplayName("a value that is a symbol nothing defines says so")
    @ValueSource(strings = {"k = ${|A}\n", "#define A\n#undef A\nk = ${|A}\n", "[s]\nk = ${ |A }\n"})
    void undefinedValue(@NotNull final String lines) {
        try (Fixture fixture = Fixture.of("#xini 1\n" + lines)) {
            assertThat(fixture.hover()).isEqualTo("```xini\nA\n```\n\n---\n\nNot defined here.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("a value that is a symbol in a branch not taken says so")
    void inactiveValue() {
        try (Fixture fixture = Fixture.of("#xini 1\n#define A 7\n[s]\n#if false\nk = ${|A}\n#endif\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\nA\n```\n\n---\n\nIn a branch that is not taken.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @ParameterizedTest
    @DisplayName("a number that is written like a name is no symbol")
    @ValueSource(strings = {"NaN", "Infinity"})
    void numberIsNoSymbol(@NotNull final String word) {
        try (Fixture fixture = Fixture.of("#xini 1.1\n#scripts allow\nk: float = ${ |" + word + " }\n")) {
            assertThat(fixture.hover()).isNull();
        }
    }

    @Test
    @DisplayName("a symbol inside a larger script expression shows its value")
    void symbolInExpression() {
        try (Fixture fixture = Fixture.of(
                "#xini 1.1\n#scripts allow\n#define A 7\nk = ${ |A + 1 }\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\nA: long = 7\n```\n\n*a.xini, line 3*");
            assertThat(fixture.targets()).containsExactly("a.xini 33-34");
        }
    }

    @ParameterizedTest
    @DisplayName("override before a function shows and finds the function below")
    @ValueSource(strings = {"fn f() -> int = |", "mut fn f() { }"})
    void overrideFunction(@NotNull final String shape) {
        final String own = shape.startsWith("fn") ? "fn f() -> int = 2" : "mut fn f() { }";
        final String below = shape.startsWith("fn") ? "open fn f() -> int = 1" : "open mut fn f() { }";
        for (final String section : new String[] {"", "[db]\n"}) {
            final String head = "#xini 1.1\n#scripts allow\n";
            try (Fixture fixture = Fixture.of(head + "#include 'b.xini'\n" + section + "|override " + own + "\n",
                    head + section + below + "\n")) {
                final String path = section.isEmpty() ? "f" : "db.f";
                final int line = section.isEmpty() ? 3 : 4;
                assertThat(fixture.hover()).isEqualTo(
                        "```xini\noverride " + path + "\n```\n\n---\n\n**Overrides:** b.xini, line " + line);
                assertThat(fixture.targets()).hasSize(1).first().asString().startsWith("b.xini ");
            }
        }
    }

    @Test
    @DisplayName("override before a section header shows and finds the header below")
    void overrideSection() {
        try (Fixture fixture = Fixture.of("#xini 1\n#include 'b.xini'\n|override [db]\nx = 1\n",
                "#xini 1\n[db]\ny = 1\n")) {
            assertThat(fixture.hover()).isEqualTo(
                    "```xini\noverride [db]\n```\n\n---\n\n**Overrides:** b.xini, line 2");
            assertThat(fixture.targets()).containsExactly("b.xini 9-11");
        }
    }

    @Test
    @DisplayName("override that nothing accepts overrides nothing, and a check cannot be overridden")
    void overrideFunctionOfNothing() {
        final String head = "#xini 1.1\n#scripts allow\n";
        for (final String below : new String[] {"fn f() -> int = 1\n", "x = 1\n"}) {
            try (Fixture fixture = Fixture.of(head + "#include 'b.xini'\n|override fn f() -> int = 2\n",
                    head + below)) {
                assertThat(fixture.hover()).as(below).isEqualTo("```xini\noverride\n```\n\n---\n\nOverrides nothing.");
                assertThat(fixture.targets()).as(below).isEmpty();
            }
        }
        try (Fixture fixture = Fixture.of(head + "#include 'b.xini'\n|override [db]\n", head + "[x]\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\noverride\n```\n\n---\n\nOverrides nothing.");
        }
        try (Fixture fixture = Fixture.of(head + "#include 'b.xini'\n|override check c = true\n",
                head + "check c = true\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\noverride\n```\n\n---\n\nA check cannot be overridden.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @Test
    @DisplayName("@allow on its name shows every check it silences")
    void allowOfSeveral() {
        try (Fixture fixture = Fixture.of(
                "#xini 1.1\n#scripts allow\nscript {\n@|allow(\"zzz\", \"unused\")\nfn f() -> int = 1\n}\n")) {
            assertThat(fixture.hover())
                    .isEqualTo("```xini\n@allow(\"unused\")\n```\n\n---\n\n"
                            + "Silences XINI2801, which reports an unused value or variable.");
        }
    }

    @Test
    @DisplayName("the words of conditions, #include and #module explain them")
    void moreDirectiveWords() {
        final Map<String, String> words = Map.of(
                "#xini 1\n|#if true\n#endif\n", "#if", "#xini 1\n|#ifdef A\n#endif\n", "#if",
                "#xini 1\n#if true\n|#elif A\n#endif\n", "#if", "#xini 1\n#if true\n|#else\n#endif\n", "#if",
                "#xini 1\n#if true\n|#endif\n", "#if", "#xini 1\n|#undef A\n", "#undef",
                "#xini 1\n|#include 'b.xini'\n", "#include", "#xini 1\n|#module a.b\n", "#module");
        words.forEach((text, word) -> {
            try (Fixture fixture = Fixture.of(text)) {
                assertThat(fixture.hover()).as(text).startsWith("```xini\n" + word + "\n```\n");
                assertThat(fixture.targets()).as(text).isEmpty();
            }
        });
    }

    @Test
    @DisplayName("override shows and finds the definition it overrides")
    void override() {
        try (Fixture fixture = Fixture.of("#xini 1\n#include 'b.xini'\n|override port = 2\n",
                "#xini 1\n\nport = 1\n")) {
            assertThat(fixture.hover()).isEqualTo(
                    "```xini\noverride port\n```\n\n---\n\n**Overrides:** b.xini, line 3");
            assertThat(fixture.targets()).containsExactly("b.xini 9-13");
        }
    }

    @Test
    @DisplayName("override without a lower definition, or refused by a final one, overrides nothing")
    void overrideOfNothing() {
        for (final String below : new String[] {"#xini 1\nother = 1\n", "#xini 1\nfinal port = 1\n"}) {
            try (Fixture fixture = Fixture.of("#xini 1\n#include 'b.xini'\n|override port = 2\n", below)) {
                assertThat(fixture.hover()).as(below).isEqualTo("```xini\noverride\n```\n\n---\n\nOverrides nothing.");
                assertThat(fixture.targets()).as(below).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a module in an annotation goes to its name in the header, one in a script to the file")
    void annotationModule() {
        final String below = "#xini 1.1\n#module shop.base\npub unit Wait { w = 1 }\n";
        final String head = "#xini 1.1\n#scripts allow\n#include 'b.xini'\n";
        for (final String use : new String[] {"a: |shop.base::Wait = 2w\n", "a: shop.|base::Wait = 2w\n"}) {
            try (Fixture fixture = Fixture.of(head + use, below)) {
                assertThat(fixture.hover()).contains("shop.base");
                assertThat(fixture.targets()).containsExactly("b.xini 18-27");
            }
        }
        try (Fixture fixture = Fixture.of(head + "script { fn f(a: |shop.base::Wait) -> int = 1 }\n", below)) {
            assertThat(fixture.targets()).containsExactly("b.xini 0-0");
        }
    }

    @Test
    @DisplayName("a built-in unit shows its factor and goes to its type in the library")
    void builtInUnit() {
        final Map<String, String> units = Map.of("1|h", "duration\n\n```xini\nh = 60 min\n```",
                "1|ns", "duration\n\n```xini\nns\n```", "1|KiB", "size\n\n```xini\nKiB = 1024 B\n```",
                "1|MiB", "size\n\n```xini\nMiB = 1024 KiB\n```", "1|B", "size\n\n```xini\nB\n```");
        units.forEach((value, text) -> {
            final String type = text.startsWith("duration") ? "duration" : "size";
            try (Fixture fixture = Fixture.of("#xini 1\nk: " + type + " = " + value + "\n")) {
                assertThat(fixture.hover()).startsWith("xini:prelude › quantity › ").endsWith(" › " + text);
                assertThat(fixture.targets()).hasSize(1).first().asString().contains(type);
            }
        });
    }

    @Test
    @DisplayName("@allow shows what it silences and a wildcard what it matches")
    void attributeAndWildcard() {
        final String head = "#xini 1.1\n#scripts allow\nscript {\n";
        final Map<String, String> cases = Map.of(
                "@|allow(\"unused\")",
                "```xini\n@allow(\"unused\")\n```\n\n---\n\n"
                        + "Silences XINI2801, which reports an unused value or variable.",
                "@allow(\"|shadowed-check\")",
                "```xini\n@allow(\"shadowed-check\")\n```\n\n---\n\n"
                        + "Silences XINI2814, which reports a name that hides a check function.",
                "@allow(\"|other\")", "```xini\n@allow\n```\n\n---\n\nSilences nothing.",
                "@|allow()", "```xini\n@allow\n```\n\n---\n\nSilences nothing.");
        cases.forEach((attribute, text) -> {
            try (Fixture fixture = Fixture.of(head + attribute + "\nfn f() -> int = 1\n}\n")) {
                assertThat(fixture.hover()).isEqualTo(text);
                assertThat(fixture.targets()).isEmpty();
            }
        });
        try (Fixture fixture = Fixture.of(head + "fn f() -> int { let |_ = 1; 2 }\n}\n")) {
            assertThat(fixture.hover()).isEqualTo("```xini\n_\n```\n\n---\n\nMatches anything and binds nothing.");
            assertThat(fixture.targets()).isEmpty();
        }
    }

    @ParameterizedTest
    @DisplayName("broken directives and attributes answer without an exception, and twice the same")
    @ValueSource(strings = {"#if\n#endif\n", "#ifdef\n", "#ifndef\n#else\n", "#elif A\n", "#if (((\n#endif\n",
            "#scripts\n", "#scripts maybe\n", "#define\n", "#define 1\n", "#undef\n", "k = ${}\n", "override\n",
            "#scripts allow\nscript { @allow() fn f() -> int = 1 }\n", "#scripts allow\nscript { @allow(\"", "#if a.\n",
            "#define A \"x\nk = ${A}\n", "a: shop.:: = 1\n", "a: ::T = 1\n"})
    void brokenInput(@NotNull final String lines) {
        final String text = "#xini 1.1\n" + lines;
        for (int offset = 0; offset <= text.length(); offset++) {
            try (Fixture fixture = Fixture.of(text.substring(0, offset) + "|" + text.substring(offset))) {
                assertThat(fixture.hover()).isEqualTo(fixture.hover());
                assertThat(fixture.targets()).isEqualTo(fixture.targets());
            }
        }
    }

    @Test
    @DisplayName("a file of the INI level has no directives")
    void iniFile() {
        for (final String text : new String[] {"|#define FAST\nk = 1\n", "#ifdef |FAST\nk = 1\n"}) {
            final int caret = text.indexOf('|');
            try (Fixture fixture = new Fixture(XiniAnalysis.open("file:///w/a.ini", text.replace("|", "")), caret)) {
                assertThat(fixture.hover()).isNull();
                assertThat(fixture.targets()).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a condition with 5,000 nested parentheses is read without recursion")
    void deepCondition() {
        final String text = "#xini 1\n#define FAST\n#if " + "(".repeat(5_000) + "FAST" + ")".repeat(5_000)
                + "\n#endif\n#ifdef |FAST\n#endif\n";
        try (Fixture fixture = Fixture.of(text)) {
            assertThat(fixture.hover()).isEqualTo("```xini\nFAST: bool = true\n```\n\n*a.xini, line 2*");
        }
    }

    @Test
    @DisplayName("the number of steps grows with the file and not with symbols times uses")
    void oneWalk() {
        final int small = polls(256, 1_250);
        final int large = polls(1_024, 5_000);
        assertThat(small).isPositive();
        assertThat(large).isLessThanOrEqualTo(small * 5);
    }

    @Test
    @DisplayName("every kind of site answers hover and definition or has a reason not to")
    void everySiteHasAnAnswerOrAReason() {
        final Set<Class<?>> hover = new HashSet<>(NO_HOVER.keySet());
        final Set<Class<?>> definition = new HashSet<>(NO_DEFINITION.keySet());
        final List<Site> sites = new ArrayList<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .documentHighlights((context, _) -> {
                    try (NavigationLoad load = NavigationLoad.open(context)) {
                        assertThat(load).isNotNull();
                        sites.addAll(load.index(load.document()).all());
                    }
                    return List.of();
                })
                .build();
        final MapFileLoader files = new MapFileLoader().put(OTHER, BASE);
        try (XiniAnalysis probe = XiniAnalysis.open(ROOT, EVERYTHING, probing, LibraryDocuments.over(files))) {
            probe.analysis().documentHighlights(new FilePosition(probe.file(), 0), Cancellation.none());
        }
        try (Fixture fixture = Fixture.of("|" + EVERYTHING, BASE)) {
            for (final Site site : sites) {
                if (fixture.hover(site.span().start()) != null) {
                    hover.add(site.getClass());
                }
                if (!fixture.targets(site.span().start()).isEmpty()) {
                    definition.add(site.getClass());
                }
            }
        }
        assertThat(hover).containsExactlyInAnyOrder(Site.class.getPermittedSubclasses());
        assertThat(definition).containsExactlyInAnyOrder(Site.class.getPermittedSubclasses());
    }

    /**
     * Counts the cancellation polls of the walk over a file with many symbols.
     *
     * @param symbols the number of symbols
     * @param uses the number of places that read one
     * @return the number of polls
     */
    private static int polls(final int symbols, final int uses) {
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int index = 0; index < symbols; index++) {
            text.append("#define S").append(index).append('\n');
        }
        for (int index = 0; index < uses; index++) {
            text.append("k").append(index).append(" = ${S").append(index % symbols).append("}\n");
        }
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger found = new AtomicInteger();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .documentHighlights((context, _) -> {
                    try (NavigationLoad load = NavigationLoad.open(context)) {
                        assertThat(load).isNotNull();
                        final SiteIndex index = load.index(load.document());
                        final List<Site> sites = DirectiveSites.of(load.load(), load.document(), index.document(),
                                load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES,
                                        new FileKey(load.load().key(), load.document())),
                                List.of(), List.of(), () -> {
                                    polls.incrementAndGet();
                                    return false;
                                });
                        sites.stream().filter(Site.SymbolUse.class::isInstance).forEach(_ -> found.incrementAndGet());
                    }
                    return List.of();
                })
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text.toString(), probing)) {
            fixture.analysis().documentHighlights(new FilePosition(fixture.file(), 0), Cancellation.none());
        }
        assertThat(found).hasValue(uses);
        return polls.get();
    }

    /**
     * An open document with a caret.
     *
     * @param analysis the open document
     * @param caret the offset of the caret
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Fixture(@NotNull XiniAnalysis analysis, int caret) implements AutoCloseable {

        /**
         * Opens a document alone.
         *
         * @param marked the text with a {@code |} at the caret
         * @return the fixture
         */
        @NotNull
        static Fixture of(@NotNull final String marked) {
            return of(marked, "#xini 1\n");
        }

        /**
         * Opens a document beside another file.
         *
         * @param marked the text with a {@code |} at the caret
         * @param other the text of {@code b.xini}
         * @return the fixture
         */
        @NotNull
        static Fixture of(@NotNull final String marked, @NotNull final String other) {
            final int caret = marked.indexOf('|');
            return new Fixture(XiniAnalysis.open(ROOT, marked.substring(0, caret) + marked.substring(caret + 1),
                    XiniLanguageFeatures.create(), LibraryDocuments.over(new MapFileLoader().put(OTHER, other))),
                    caret);
        }

        /**
         * Requests the hover at the caret.
         *
         * @return its text, or {@code null} without one
         */
        @Nullable
        String hover() {
            return this.hover(this.caret);
        }

        /**
         * Requests the hover at an offset.
         *
         * @param offset the offset
         * @return its text, or {@code null} without one
         */
        @Nullable
        String hover(final int offset) {
            final Hover hover = this.analysis.analysis()
                    .hover(new FilePosition(this.analysis.file(), offset), Cancellation.none());
            return hover == null ? null : hover.contents().value();
        }

        /**
         * Requests the definition at the caret.
         *
         * @return the last segment of each target's file with the range of the name
         */
        @NotNull
        List<String> targets() {
            return this.targets(this.caret);
        }

        /**
         * Requests the definition at an offset.
         *
         * @param offset the offset
         * @return the last segment of each target's file with the range of the name
         */
        @NotNull
        List<String> targets(final int offset) {
            final List<String> found = new ArrayList<>();
            for (final NavigationTarget target : this.analysis.analysis()
                    .definition(new FilePosition(this.analysis.file(), offset), Cancellation.none())) {
                final TextRange name = target.focusRange();
                final String path = this.analysis.analysis().path(target.file()).value();
                found.add(path.substring(path.lastIndexOf('/') + 1) + " " + name.start() + "-" + name.end());
            }
            return found;
        }

        /**
         * Closes the document.
         */
        @Override
        public void close() {
            this.analysis.close();
        }
    }
}
