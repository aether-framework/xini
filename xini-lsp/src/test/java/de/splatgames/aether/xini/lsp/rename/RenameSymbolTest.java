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

package de.splatgames.aether.xini.lsp.rename;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which places a rename of a preprocessor symbol changes, and what keeps it from being renamed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameSymbolTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("every place of a symbol changes and no other one")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            // directives, in every branch
            "#define ^S\\n#ifdef S\\na = 1\\n#endif~ T ~ #define T\\n#ifdef T\\na = 1\\n#endif",
            "#define S 3\\n#if ^S > 2 && defined(S)\\na = 1\\n#elif !S\\na = 2\\n#endif"
                    + "~ T ~ #define T 3\\n#if T > 2 && defined(T)\\na = 1\\n#elif !T\\na = 2\\n#endif",
            "#define S 3\\n#undef ^S\\n#ifndef S\\na = 1\\n#endif"
                    + "~ T ~ #define T 3\\n#undef T\\n#ifndef T\\na = 1\\n#endif",
            "#ifdef P\\n#define S 1\\n#else\\n#define ^S 2\\n#endif\\na = ${S}"
                    + "~ T ~ #ifdef P\\n#define T 1\\n#else\\n#define T 2\\n#endif\\na = ${T}",
            "#ifdef P\\n#define ^S 1\\n#endif\\na = 1\\n#ifdef S\\nb = ${S}\\n#endif"
                    + "~ T ~ #ifdef P\\n#define T 1\\n#endif\\na = 1\\n#ifdef T\\nb = ${T}\\n#endif",
            // values
            "#define S 3\\na = ${^S}\\nb = ${ S }~ T ~ #define T 3\\na = ${T}\\nb = ${ T }",
            "#define ^S 3\\nS = 5\\na = ${S}\\nb = S\\nc = \"${S}\" ; S~ T ~ #define T 3\\nS = 5\\na = ${T}\\nb = S\\n"
                    + "c = \"${S}\" ; S",
            "#define ^S 3\\nm = SLOW~ SLOW ~ #define SLOW 3\\nm = SLOW",
            // names with dots
            "#define ^a.b 3\\nx = ${a.b}\\n[a]\\nb = 4~ c.d.e ~ #define c.d.e 3\\nx = ${c.d.e}\\n[a]\\nb = 4",
            "#define a.b 3\\nx = ${ a.^b + 1 }~ c ~ #define c 3\\nx = ${ c + 1 }",
            "#define ^a 3\\n#define a.b 4\\nx = ${a.b}~ c ~ #define c 3\\n#define a.b 4\\nx = ${a.b}",
            // scripts
            "#define ^S 3\\nx = ${ S + S * 2 }\\nscript { fn f() -> int = S; }"
                    + "~ T ~ #define T 3\\nx = ${ T + T * 2 }\\nscript { fn f() -> int = T; }",
            "#define S 3\\nscript { fn f() -> string = \"n \\{^S}\"; }"
                    + "~ T ~ #define T 3\\nscript { fn f() -> string = \"n \\{T}\"; }",
            "#define ^S 3\\nscript { struct B { S: int } fn f() -> B { B { S } } fn g(b: B) -> int = b.S; }"
                    + "~ T ~ #define T 3\\nscript { struct B { S: int } fn f() -> B { B { S: T } } fn g(b: B) -> int"
                    + " = b.S; }",
            "#define ^S 3\\nscript { fn f(S: int) -> int = S; }\\nx = ${ f(S) }"
                    + "~ T ~ #define T 3\\nscript { fn f(S: int) -> int = S; }\\nx = ${ f(T) }",
            "#define ^S 3\\n[s]\\nfn S() -> int = 4\\nx = ${ self.S() + S }"
                    + "~ T ~ #define T 3\\n[s]\\nfn S() -> int = 4\\nx = ${ self.S() + T }"})
    void changesEveryPlace(@NotNull final String before, @NotNull final String name, @NotNull final String after) {
        try (RenameFixture files = RenameFixture.script(before.replace("\\n", "\n") + "\n")) {
            assertThat(files.body(name)).isEqualTo(after.replace("\\n", "\n") + "\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("symbols change in files that do not run their scripts too")
    @ValueSource(strings = {"", "#scripts deny\n", "#scripts text\n"})
    void renamesWithoutScripts(@NotNull final String mode) {
        final String text = "#xini 1\n" + mode + "#define S 3\n#ifdef S\nx = ${S}\n#endif\ny = ${ S + 1 }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", text.replace("#ifdef S", "#ifdef ^S"))) {
            assertThat(files.renamed("T")).containsEntry("a.xini", "#xini 1\n" + mode
                    + "#define T 3\n#ifdef T\nx = ${T}\n#endif\ny = ${ T + 1 }\n");
        }
    }

    @ParameterizedTest(name = "#xini {0}")
    @DisplayName("a symbol of the same name in an included or including file stays")
    @ValueSource(strings = {"1", "1.1"})
    void staysInItsFile(@NotNull final String version) {
        final String head = "#xini " + version + "\n";
        final String own = head + "#scripts allow\n#include 'b.xini'\n#define ^S 3\nx = ${S}\n";
        final String other = head + "#define S 4\ny = ${S}\n";
        final String top = head + "#include 'a.xini'\n#define S 5\nz = ${S}\n";
        try (RenameFixture files = RenameFixture.open("a.xini", own, "b.xini", other, "c.xini", top)) {
            assertThat(files.renamed("T")).containsEntry("b.xini", other).containsEntry("c.xini", top)
                    .containsEntry("a.xini", head + "#scripts allow\n#include 'b.xini'\n#define T 3\nx = ${T}\n");
        }
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("a place in the way and a name that means something refuse the rename")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            // the form of the name
            "#define ^S 3~ 3a ~ `3a` cannot be the name of a symbol: use letters a to z, digits, `_` and dots between"
                    + " its parts.",
            "#define ^S 3~ true ~ `true` cannot be the name of a symbol: use letters a to z, digits, `_` and dots"
                    + " between its parts.",
            "#define ^S 3~ os.x ~ Names that start with `os` belong to XINI, and a file cannot define them.",
            "#define ^S 3\\nx = ${S}~ match ~ `match` is a word of the language and cannot be read as a symbol."
                    + " @ a.xini:41 S",
            // the new name in use
            "#define ^S 3\\n#define T 4~ T ~ `T` is a symbol of this file already, so nothing was renamed."
                    + " @ a.xini:43 T",
            "#define ^S 3\\n#ifdef T\\na = 1\\n#endif~ T ~ `T` is a symbol of this file already, so nothing was"
                    + " renamed. @ a.xini:42 T",
            "#define ^S 3\\nscript { const T: int = 4; }~ T ~ `T` is declared in this file, and a symbol cannot have"
                    + " the name of a declaration, so nothing was renamed. @ a.xini:50 T",
            "#define ^S 3\\na = 1\\n#ifdef P\\nscript { fn T() -> int = 4; }\\n#endif~ T ~ `T` is declared in this"
                    + " file, and a symbol cannot have the name of a declaration, so nothing was renamed."
                    + " @ a.xini:62 T",
            "#define ^S 3\\nunit T { t = 1 }~ T ~ `T` is declared in this file, and a symbol cannot have the name of"
                    + " a declaration, so nothing was renamed. @ a.xini:40 T",
            "#define ^S 3\\na = 1\\n#ifdef P\\nb = ${T}\\n#endif~ T ~ `T` is read here already and would mean this"
                    + " symbol, so nothing was renamed. @ a.xini:56 T",
            "#define ^S 3\\nscript { fn f(T: int) -> int = S + T; }~ T ~ `T` would change what this name means, so"
                    + " nothing was renamed. @ a.xini:66 S",
            // places that nobody can tell
            "#define ^S 3\\na = 1\\n#ifdef P\\nb = ${ S + 1 }\\n#endif~ T ~ `S` also stands in this branch, which is"
                    + " not active, so its meaning is not known. @ a.xini:57 S",
            "#ifdef P\\n#define ^S 3\\n#endif\\nscript { const S: int = 4; }\\na = ${ S + 1 }~ T ~ This is another"
                    + " `S`, and a condition decides which of the two this file means, so nothing was renamed."
                    + " @ a.xini:66 S"})
    void refuses(@NotNull final String text, @NotNull final String name, @NotNull final String reason) {
        try (RenameFixture files = RenameFixture.script(text.replace("\\n", "\n") + "\n")) {
            assertThat(files.refused(name)).isEqualTo(reason);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a whole value that can mean something else in another branch refuses the rename")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "#ifdef P\\n#define ^S 1\\n#else\\nscript { const S: int = 5; }\\n#endif\\nb = ${S}",
            "#ifdef P\\n#define ^S 1\\n#endif\\n#ifndef P\\nscript { const S: int = 5; }\\n#endif\\nb = ${S}",
            "#ifdef P\\n#define ^None 1\\n#endif\\nb: int? = ${None}",
            "#define ^S 1\\n#undef S\\nscript { const S: int = 5; }\\n#ifdef P\\nb = ${S}\\n#endif",
            "#define S 1\\n#undef S\\nscript { const S: int = 5; }\\n#ifdef P\\nb = ${^S}\\n#endif",
            "#define ^S 1\\n#ifdef P\\n#undef S\\nscript { const S: int = 5; }\\n#endif\\nb = ${S}",
            "#ifdef P\\n#define ^S 1\\n#else\\nscript { use lib::S; }\\n#endif\\nb = ${S}",
            "#ifdef P\\n#define ^S 1\\n#else\\nscript { use lib::R as S; }\\n#endif\\nb = ${S}",
            "#ifdef P\\n#define ^a.b 1\\n#else\\nscript { struct A { b: int } const a: A = A { b: 5 }; }\\n#endif\\n"
                    + "b = ${a.b}"})
    void refusesAValueWithTwoMeanings(@NotNull final String text) {
        final String body = text.replace("\\n", "\n") + "\n";
        final String root = "#xini 1\n#scripts allow\n" + (body.contains("use lib") ? "#include 'lib.xini'\n" : "")
                + body;
        final String name = body.contains("None") ? "None" : body.contains("a.b") ? "a.b" : "S";
        final String library = "#xini 1\n#module lib\nscript { pub const S: int = 5; pub const R: int = 6; }\n";
        final String plain = root.replace("^", "");
        try (RenameFixture files = RenameFixture.open("a.xini", root, "lib.xini", library)) {
            assertThat(files.refused("T")).isEqualTo("`" + name + "` has another meaning in this file too, and a "
                    + "condition decides which of the two is read here, so nothing was renamed. @ a.xini:"
                    + (plain.indexOf("${" + name + "}") + 2) + " " + name);
        }
    }

    @Test
    @DisplayName("without a condition a value that reads the symbol changes, whatever else has the name")
    void renamesWithoutACondition() {
        try (RenameFixture files = RenameFixture.script("#define ^None 1\na = ${None}\n")) {
            assertThat(files.body("T")).isEqualTo("#define T 1\na = ${T}\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that no symbol can have is no symbol, and nothing is thrown while it is typed")
    @ValueSource(strings = {"#define ^S(x) x", "#define ^1BAD 1", "#define ^S, 3", "#define ^S=3", "#undef ^a..b",
            "#ifdef ^a-b\na = 1\n#endif", "#if ^a..b\na = 1\n#endif", "#define ^S. 3", "#define ^a. b"})
    void ignoresAMalformedName(@NotNull final String text) {
        try (RenameFixture files = RenameFixture.script(text + "\n")) {
            assertThat(files.prepare() instanceof RenameTarget).as("offers a name").isFalse();
            assertThat(files.rename("T") instanceof RenameResult.Edits).as("changes the file").isFalse();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a malformed name that begins with the symbol refuses the rename")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {"#define S, 3 ~ 43 S,", "#undef S-b ~ 42 S-b"})
    void refusesBesideAMalformedName(@NotNull final String line, @NotNull final String place) {
        try (RenameFixture files = RenameFixture.script("#define ^S 3\n" + line + "\n")) {
            assertThat(files.refused("T")).isEqualTo("`S` also stands here, and an error in this file hides what it "
                    + "means. @ a.xini:" + place);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a symbol that no line of the file defines says whose it is")
    @CsvSource(delimiter = '~', quoteCharacter = '|', value = {
            "#ifdef ^P\\na = 1\\n#endif~ `P` has no `#define` in this file: only the application can give it another"
                    + " name.",
            "#if ^os.name == \"x\"\\na = 1\\n#endif~ `os.name` belongs to XINI and cannot be renamed."})
    void refusesSymbolsOfOthers(@NotNull final String text, @NotNull final String reason) {
        try (RenameFixture files = RenameFixture.script(text.replace("\\n", "\n") + "\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameRefusal.class,
                    refusal -> assertThat(refusal.reason()).isEqualTo(reason));
            assertThat(files.rename("T")).isInstanceOfSatisfying(RenameRefusal.class,
                    refusal -> assertThat(refusal.reason()).isEqualTo(reason));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the whole name is offered at every place, its dots included")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "#define a.^b 3~ 31 ~ 34", "#define a.b 3\\n#if a^.b\\nx = 1\\n#endif~ 41 ~ 44",
            "#define a.b 3\\nx = ${ ^a.b }~ 44 ~ 47", "#define a.b 3\\nx = ${ a.b^ + 1 }~ 44 ~ 47"})
    void offersTheWholeName(@NotNull final String text, final int start, final int end) {
        try (RenameFixture files = RenameFixture.script(text.replace("\\n", "\n") + "\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameTarget.class, target -> {
                assertThat(target.placeholder()).isEqualTo("a.b");
                assertThat(target.range().start()).isEqualTo(start);
                assertThat(target.range().end()).isEqualTo(end);
            });
        }
    }

    @Test
    @DisplayName("the notice speaks of the application only where it may set the symbol")
    void tellsAboutTheApplication() {
        try (RenameFixture files = RenameFixture.script("#define ^S 3\n")) {
            assertThat(files.rename("T")).isInstanceOfSatisfying(RenameResult.Edits.class,
                    edits -> assertThat(edits.notice()).isNull());
        }
        try (RenameFixture files = RenameFixture.script("#ifndef S\n#define ^S 3\n#endif\n")) {
            assertThat(files.rename("T")).isInstanceOfSatisfying(RenameResult.Edits.class,
                    edits -> assertThat(edits.notice()).isEqualTo("This file also reads `S` where no `#define` came"
                            + " before. If your application sets it, change it there too."));
        }
    }

    @Test
    @DisplayName("a request can be cancelled at every step, and two answers are equal")
    void stopsWhenAsked() {
        try (RenameFixture files = RenameFixture.script("#define ^S 3\n#ifdef S\nx = ${ S + 1 }\n#endif\n")) {
            final RenameResult whole = files.rename("T");
            final AtomicInteger polls = new AtomicInteger();
            files.rename("T", () -> polls.incrementAndGet() < 0);
            final int total = polls.get();
            assertThat(total).isGreaterThan(20);
            for (int trip = 0; trip < total; trip += Math.max(1, total / 100)) {
                final int last = trip;
                final AtomicInteger seen = new AtomicInteger();
                assertThatThrownBy(() -> files.rename("T", () -> seen.incrementAndGet() > last))
                        .as("cancelled after %d of %d", last, total).isInstanceOf(CancelledException.class);
            }
            assertThat(whole).isInstanceOf(RenameResult.Edits.class);
            assertThat(files.rename("T")).isEqualTo(whole);
        }
    }
}
