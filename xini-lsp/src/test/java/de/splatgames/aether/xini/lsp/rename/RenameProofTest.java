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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a rename which would change a meaning changes nothing and names the place that is in the way.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameProofTest {

    /**
     * Number of characters in front of each body.
     */
    private static final int HEAD = 23;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a new name that takes over another name is refused with a place")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { fn f() -> int { let cc = 1; { let ^dd = 2; cc + dd } } } ~ cc ~ would change what this"
                    + " name means",
            "script { fn f() -> int { let ^cc = 1; { let dd = 2; cc + dd } } } ~ dd ~ would change what this"
                    + " name means",
            "script { fn f(cc: int) -> int { let ^dd = 2; cc + dd } } ~ cc ~ would change what this name means",
            "script { fn cc() -> int = 1; fn f() -> int { let ^dd = 2; cc() + dd } } ~ cc ~ here",
            "script { fn f(v: int) -> int { let ^dd = 2; max(v, dd) } } ~ max ~ here",
            "script { fn cc() -> int = 1; fn ^dd() -> int = 2; } ~ cc ~ there would be an error here",
            "script { struct P { x: int, ^y: int } } ~ x ~ there would be an error here",
            "script { enum E { A, ^B } } ~ A ~ there would be an error here",
            "unit Ticks { t = 1, ^sec = 20t } ~ t ~ there would be an error here"})
    void refusesACapture(@NotNull final String body, @NotNull final String name, @NotNull final String reason) {
        try (RenameFixture files = RenameFixture.script(body + "\n")) {
            assertThat(files.refused(name)).contains(reason.strip()).contains(" @ a.xini:");
        }
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a missing sign in a file that mentions a secret is no new error after a rename")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "secret k = \"x\"\\n ~ total",
            "`` ~ secrets"})
    void keepsAMissingSignBesideASecret(@Nullable final String head, @NotNull final String name) {
        final String body = (head == null ? "" : head.replace("\\n", "\n"))
                + "script {\n  fn ^f() -> int {\n    let a = 1\n    let b = 2;\n    a + b\n  }\n}\n";
        try (RenameFixture files = RenameFixture.script(body)) {
            assertThat(files.body(name)).isEqualTo(body.replace("^f", name));
        }
    }

    @Test
    @DisplayName("the refusal names the name that would mean something else")
    void namesTheCapturedPlace() {
        final String body = "script { fn f() -> int { let cc = 1; { let ^dd = 2; cc + dd } } }\n";
        try (RenameFixture files = RenameFixture.script(body)) {
            assertThat(files.refused("cc")).isEqualTo("`cc` would change what this name means, so nothing was renamed. "
                    + "@ a.xini:" + (HEAD + body.replace("^", "").indexOf("cc + dd")) + " cc");
        }
    }

    @Test
    @DisplayName("an import that the new name would hide is refused")
    void refusesToHideAnImport() {
        try (RenameFixture files = RenameFixture.open(
                "a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\n"
                        + "script { use base::f; fn h() -> int { let ^g = 1; f() + g } }\n",
                "b.xini", "#xini 1\n#scripts allow\n#module base\nscript { pub fn f() -> int = 1; }\n")) {
            assertThat(files.refused("f")).contains("@ a.xini:");
        }
    }

    @Test
    @DisplayName("a name that is taken in another function is free")
    void allowsANameOfAnotherFunction() {
        try (RenameFixture files = RenameFixture.script(
                "script { fn f() -> int { let ^a = 1; a } fn g() -> int { let b = 2; b } }\n")) {
            assertThat(files.body("b")).isEqualTo(
                    "script { fn f() -> int { let b = 1; b } fn g() -> int { let b = 2; b } }\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"T", "Pt", "Coordinates"})
    @DisplayName("an error that marks the last character of the name is no new error")
    void keepsAnErrorAtTheEndOfTheName(@NotNull final String name) {
        try (RenameFixture files = RenameFixture.script(
                "script { struct ^Point { x: int }\nfn f(p: int) -> Point\nfn g() -> int = 1; }\n")) {
            assertThat(files.body(name)).isEqualTo("script { struct " + name
                    + " { x: int }\nfn f(p: int) -> " + name + "\nfn g() -> int = 1; }\n");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a place whose meaning is not known refuses the rename")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { fn ^spawn() -> int = 1; }\\n#if false\\nk = ${ spawn() }\\n#endif ~ not active ~ spawn",
            "script { fn ^spawn() -> int = 1; }\\n#if false\\nk = ${ \"\\{spawn()}\" }\\n#endif ~ not active ~ spawn",
            "unit Ticks { t = 1, ^sec = 20t }\\n#if false\\nk: Ticks = 4sec\\n#endif ~ not active ~ sec",
            "script { enum ^Mode { A } }\\n#if false\\nk: Mode = \"A\"\\n#endif ~ not active ~ Mode",
            "script { enum Mode { ^Fast, Slow } }\\nk: Mode = \"Fast\" ~ This value may mean ~ Fast",
            "script { struct P { ^x: int } fn f(p: P) -> int = p.x; fn g() -> int = nope().x; } ~ not known ~ x"})
    void refusesAnUnknownPlace(@NotNull final String body, @NotNull final String reason, @NotNull final String text) {
        final String written = body.replace("\\n", "\n") + "\n";
        try (RenameFixture files = RenameFixture.script(written)) {
            assertThat(files.refused("other")).contains(reason.strip()).endsWith(
                    " @ a.xini:" + (HEAD + written.replace("^", "").lastIndexOf(text.strip())) + " " + text.strip());
        }
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("a new name that a branch which is not active holds already is refused there")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { fn ^f() -> int { 1 } }\\n#ifdef PROD\\nscript { fn life() -> int { 3 } }\\n#endif ~ life",
            "script { fn ^f() -> int { 1 } }\\n#if PROD\\nk = 1\\n#else\\nk = ${ max(1, 2) }\\n#endif ~ max",
            "script { enum ^E { A } }\\n#ifdef PROD\\nunit Life { t = 1 }\\n#endif ~ Life",
            "unit Ticks { t = 1, ^sec = 20t }\\n#ifdef PROD\\nk = ${ 3round }\\n#endif ~ round"})
    void refusesANameOfAnInactiveBranch(@NotNull final String body, @NotNull final String name) {
        final String written = body.replace("\\n", "\n") + "\n";
        try (RenameFixture files = RenameFixture.script(written)) {
            assertThat(files.refused(name)).startsWith("`" + name + "` stands in this branch already, which is not "
                    + "active, so nothing was renamed. @ a.xini:").endsWith(' ' + name);
        }
    }

    @Test
    @DisplayName("a branch whose condition has an error hides its names as well")
    void refusesABranchWithAnError() {
        try (RenameFixture files = RenameFixture.script("script { fn ^f() -> int = 1; }\n#if ENV == \"prod\"\n"
                + "k = ${ f() }\n#endif\n")) {
            assertThat(files.refused("life")).contains("not active").contains("@ a.xini:");
        }
    }

    @Test
    @DisplayName("a name that is declared under a condition and read outside of it means something else without it")
    void refusesAConditionalDeclaration() {
        final String body = "#xini 1\n#scripts allow\n#include 'b.xini'\nscript { use base::f; }\n#ifndef PROD\n"
                + "script { fn ^f() -> int = 1; }\n#endif\nk = ${ f() }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", body, "b.xini",
                "#xini 1\n#scripts allow\n#module base\nscript { pub fn f() -> int = 2; }\n")) {
            assertThat(files.refused("life")).isEqualTo("This is another `f`, and a condition decides which of the two "
                    + "this file means, so nothing was renamed. @ a.xini:" + body.indexOf("f; }") + " f");
        }
        final String root = "#xini 1\n#scripts allow\n#include 'b.xini'\n#ifndef PROD\n"
                + "script { use base::f as ^max; }\n#endif\nk = ${ max(1, 2) }\n";
        try (RenameFixture files = RenameFixture.open("a.xini", root, "b.xini", "#xini 1\n#scripts allow\n"
                + "#module base\nscript { pub fn f(a: int, b: int) -> int = a; }\n")) {
            assertThat(files.refused("life")).isEqualTo("`max` is declared under a condition, and without it this name "
                    + "means something else, so nothing was renamed. @ a.xini:"
                    + root.replace("^", "").indexOf("max(1") + " max");
        }
        try (RenameFixture files = RenameFixture.script("#ifndef PROD\nscript { fn ^one() -> int = 1; }\n"
                + "k = ${ one() }\n#endif\n")) {
            assertThat(files.body("life")).isEqualTo("#ifndef PROD\nscript { fn life() -> int = 1; }\n"
                    + "k = ${ life() }\n#endif\n");
        }
    }

    @Test
    @DisplayName("a file that imports the name and declares it again under a condition refuses at that declaration")
    void refusesASecondDeclarationUnderACondition() {
        final String root = "#xini 1\n#scripts allow\n#include 'a.xini'\nscript { use base::f; }\n#ifndef PROD\n"
                + "script { fn f() -> int = 1; }\n#endif\nk = ${ f() }\n";
        try (RenameFixture files = RenameFixture.open("a.xini",
                "#xini 1\n#scripts allow\n#module base\nscript { pub fn ^f() -> int = 2; }\n", "b.xini", root)) {
            assertThat(files.refused("life")).isEqualTo("This is another `f`, and a condition decides which of the two "
                    + "this file means, so nothing was renamed. @ b.xini:" + root.indexOf("f() -> int") + " f");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a unit cannot be named like the second character of a number with another base")
    @ValueSource(strings = {"x", "b", "o"})
    void refusesUnitsThatStartANumber(@NotNull final String name) {
        try (RenameFixture files = RenameFixture.script("unit Ticks { t = 1, ^sec = 20t }\nk: Ticks = 0sec\n")) {
            assertThat(files.refused(name)).isEqualTo("`" + name + "` cannot be the name of a unit: `0" + name
                    + "` starts a number.");
        }
    }

    @Test
    @DisplayName("a reader that another load includes only under a condition refuses there")
    void refusesAReaderOfAnotherLoad() {
        final String base = "#xini 1\n#scripts allow\n#module base\nscript { pub fn f() -> int = 1; }\n";
        try (RenameFixture files = RenameFixture.open(
                "a.xini", base.replace("fn f", "fn ^f"),
                "a2.xini", base.replace("= 1", "= 2"),
                "c.xini", "#xini 1\n#scripts allow\n#include 'a.xini'\nk = ${ base::f() }\n",
                "one.xini", "#xini 1\n#scripts allow\n#include 'a.xini'\n#include 'c.xini'\n",
                "two.xini", "#xini 1\n#scripts allow\n#include 'a2.xini'\n#ifdef PROD\n#include 'c.xini'\n#endif\n")) {
            assertThat(files.refused("life")).contains("@ two.xini:");
        }
    }

    @Test
    @DisplayName("a file with a syntax error refuses with the place it hides")
    void refusesABrokenFile() {
        final String body = "script { fn ^spawn() -> int = 1; fn g() -> int = spawn() + ; }\n";
        try (RenameFixture files = RenameFixture.script(body)) {
            assertThat(files.refused("other")).contains("an error in this file hides what it means").contains("spawn");
        }
    }
}
