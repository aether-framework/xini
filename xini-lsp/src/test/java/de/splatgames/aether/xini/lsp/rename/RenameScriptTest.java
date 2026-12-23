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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which places a rename of a script name, a unit or a local changes in one file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class RenameScriptTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("every place of a name changes and no other one")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "script { fn ^f(a: int) -> int = a; fn g() -> int = f(1) + f(2); }"
                    + "~ life ~ script { fn life(a: int) -> int = a; fn g() -> int = life(1) + life(2); }",
            "script { fn f(a: int) -> int = a; }\\nk = ${ ^f(1) }"
                    + "~ life ~ script { fn life(a: int) -> int = a; }\\nk = ${ life(1) }",
            "script { const ^MAX: int = 3; fn f() -> int = MAX; }"
                    + "~ TOP ~ script { const TOP: int = 3; fn f() -> int = TOP; }",
            "script { fn f(^a: int) -> int { a + a } }~ b ~ script { fn f(b: int) -> int { b + b } }",
            "script { fn f() -> int { let ^a = 1; let a = a + 1; a } }"
                    + "~ b ~ script { fn f() -> int { let b = 1; let a = b + 1; a } }",
            "script { fn f() -> int { let a = 1; let ^a = a + 1; a } }"
                    + "~ b ~ script { fn f() -> int { let a = 1; let b = a + 1; b } }",
            "script { enum E { A(int), B(int) } fn f(e: E) -> int { match e { E::A(^n) | E::B(n) => n } } }"
                    + "~ m ~ script { enum E { A(int), B(int) } fn f(e: E) -> int { match e { E::A(m) | E::B(m)"
                    + " => m } } }",
            "script { struct P { ^x: int } fn f(p: P) -> P { let x = p.x; P { x } } }"
                    + "~ y ~ script { struct P { y: int } fn f(p: P) -> P { let x = p.y; P { y: x } } }",
            "script { struct P { x: int } fn f(p: P) -> P { let ^x = p.x; P { x } } }"
                    + "~ y ~ script { struct P { x: int } fn f(p: P) -> P { let y = p.x; P { x: y } } }",
            "script { enum E { A { hearts: int }, B } fn f(e: E) -> int { match e { E::A { ^hearts } => hearts,"
                    + " _ => 0 } } }"
                    + "~ life ~ script { enum E { A { hearts: int }, B } fn f(e: E) -> int { match e { E::A {"
                    + " hearts: life }"
                    + " => life, _ => 0 } } }",
            "script { enum E { A { ^hearts: int }, B } fn f(e: E) -> int { match e { E::A { hearts } => hearts,"
                    + " _ => 0 } } }"
                    + "~ life ~ script { enum E { A { life: int }, B } fn f(e: E) -> int { match e { E::A {"
                    + " life: hearts }"
                    + " => hearts, _ => 0 } } }",
            "script { struct ^P { x: int } impl P { fn of() -> P { P { x: 1 } } } fn f() -> P = P::of(); }"
                    + "~ Q ~ script { struct Q { x: int } impl Q { fn of() -> Q { Q { x: 1 } } } fn f()"
                    + " -> Q = Q::of(); }",
            "script { struct P { x: int } impl P { fn ^of() -> P { P { x: 1 } } } fn f() -> P = P::of(); }"
                    + "~ one ~ script { struct P { x: int } impl P { fn one() -> P { P { x: 1 } } } fn f() -> P"
                    + " = P::one(); }",
            "script { enum E { ^A, B } fn f(e: E) -> int { match e { E::A => 1, _ => 0 } } }"
                    + "~ C ~ script { enum E { C, B } fn f(e: E) -> int { match e { E::C => 1, _ => 0 } } }",
            "script { fn f(v: List<int>) -> int { v.map(|^p| p + 1).sum() } }"
                    + "~ q ~ script { fn f(v: List<int>) -> int { v.map(|q| q + 1).sum() } }",
            "script { fn ^f() -> int = 1; fn g() -> string = \"f \\{f()}\"; }"
                    + "~ h ~ script { fn h() -> int = 1; fn g() -> string = \"f \\{h()}\"; }",
            "unit Ticks { t = 1, ^sec = 20t }\\na: Ticks = 40sec\\nb: Ticks = ${ 2sec }"
                    + "~ tick ~ unit Ticks { t = 1, tick = 20t }\\na: Ticks = 40tick\\nb: Ticks = ${ 2tick }",
            "unit Ticks { ^t = 1, sec = 20t }\\na: Ticks = 1sec5t~ u ~ unit Ticks { u = 1, sec = 20u }\\na:"
                    + " Ticks = 1sec5u",
            "unit Ticks { t = 1, ^sec = 20t }\\na: Ticks = ${ 30.sec + Ticks::sec(2) }"
                    + "~ tick ~ unit Ticks { t = 1, tick = 20t }\\na: Ticks = ${ 30.tick + Ticks::tick(2) }",
            "unit ^Ticks { t = 1 }\\na: Ticks = 4t\\nscript { fn f(v: Ticks) -> Ticks = v; }"
                    + "~ Time ~ unit Time { t = 1 }\\na: Time = 4t\\nscript { fn f(v: Time) -> Time = v; }"})
    void changesEveryPlace(@NotNull final String before, @NotNull final String name, @NotNull final String after) {
        try (RenameFixture files = RenameFixture.script(before.replace("\\n", "\n") + "\n")) {
            assertThat(files.body(name)).isEqualTo(after.replace("\\n", "\n") + "\n");
        }
    }

    @Test
    @DisplayName("the name of a use item changes in its file, the imported name stays")
    void renamesAnAlias() {
        try (RenameFixture files = RenameFixture.open(
                "a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nscript { use base::f as ^g; fn h() ->"
                        + " int = g(); }\n",
                "b.xini", "#xini 1\n#scripts allow\n#module base\nscript { pub fn f() -> int = 1; }\n")) {
            assertThat(files.renamed("k")).containsEntry("a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\n"
                    + "script { use base::f as k; fn h() -> int = k(); }\n")
                    .containsEntry("b.xini", files.text("b.xini"));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("names of scripts change in files that do not run them too")
    @ValueSource(strings = {"", "#scripts deny\n", "#scripts text\n"})
    void renamesWithoutScripts(@NotNull final String mode) {
        final String base = "#xini 1\n" + mode + "#module base\nscript { pub fn f() -> int = 1; }\n";
        final String own = "#xini 1\n#scripts allow\n#include 'b.xini'\nk = ${ base::f() }\n";
        final String third = "#xini 1\n" + mode + "#include 'b.xini'\nk = ${ base::f() + 1 }\n";
        try (RenameFixture files = RenameFixture.open("b.xini", base.replace("fn f", "fn ^f"), "a.xini", own,
                "c.xini", third)) {
            assertThat(files.renamed("spawn")).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "b.xini", base.replace("f()", "spawn()"), "a.xini", own.replace("f()", "spawn()"),
                    "c.xini", third.replace("f()", "spawn()")));
        }
    }

    @Test
    @DisplayName("an imported name changes where it is declared, and its alias stays")
    void renamesTheImportedName() {
        try (RenameFixture files = RenameFixture.open(
                "b.xini", "#xini 1\n#scripts allow\n#module base\nscript { pub fn ^f() -> int = 1; }\n",
                "a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nscript { use base::f as g; fn h() -> int"
                        + " = g(); }\n",
                "c.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nk = ${ base::f() }\n")) {
            assertThat(files.renamed("one"))
                    .containsEntry("b.xini", "#xini 1\n#scripts allow\n#module base\nscript { pub fn one() ->"
                            + " int = 1; }\n")
                    .containsEntry("a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\n"
                            + "script { use base::one as g; fn h() -> int = g(); }\n")
                    .containsEntry("c.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nk = ${ base::one() }\n");
        }
    }

    @Test
    @DisplayName("the caret behind a name belongs to it, and the old name is offered")
    void preparesTheName() {
        try (RenameFixture files = RenameFixture.script("script { fn spawn^() -> int = 1; }\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameTarget.class, target -> {
                assertThat(target.placeholder()).isEqualTo("spawn");
                assertThat(target.range().start()).isEqualTo(35);
                assertThat(target.range().end()).isEqualTo(40);
            });
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("nothing is offered where no name stands")
    @ValueSource(strings = {"^", "k ^= 1\n", "k = 1\n; a ^comment\n", "k = 1\n^", "k = \"te^xt\"\n",
            "script { fn f() -> int = 1^2; }\n"})
    void offersNothing(@NotNull final String body) {
        try (RenameFixture files = RenameFixture.script(body)) {
            assertThat(files.prepare()).isNull();
        }
        try (RenameFixture files = RenameFixture.open("a.xini", "^")) {
            assertThat(files.prepare()).isNull();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name of somebody else is refused before the user types")
    @CsvSource(delimiter = '~', quoteCharacter = '"', value = {
            "a: ^int = 1 ~ `int` belongs to the standard library and cannot be renamed.",
            "a = ${ [1].^len() } ~ `len` belongs to the standard library and cannot be renamed.",
            "a: duration = 3^min ~ `min` is a unit of the language and cannot be renamed.",
            "script { extern fn ^now() -> int; } ~ `now` is provided by the application under this name.",
            "script { extern clock; fn f() -> int = ^clock::now().year(); } ~ `clock`"})
    void refusesForeignNames(@NotNull final String body, @NotNull final String reason) {
        try (RenameFixture files = RenameFixture.script(body + "\n")) {
            assertThat(files.prepare()).isInstanceOfSatisfying(RenameRefusal.class,
                    refusal -> assertThat(refusal.reason()).startsWith(reason.replace("``", "`")));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a word that cannot be a name is refused")
    @CsvSource(delimiter = '~', value = {
            "script { fn ^f() -> int = 1; } ~ let", "script { fn ^f() -> int = 1; } ~ 1a",
            "script { fn ^f() -> int = 1; } ~ a b", "script { fn ^f() -> int = 1; } ~ _",
            "unit Ticks { ^t = 1 } ~ t1", "unit Ticks { ^t = 1 } ~ if", "unit Ticks { ^t = 1 } ~ zäh"})
    void refusesWrongNames(@NotNull final String body, @NotNull final String name) {
        try (RenameFixture files = RenameFixture.script(body + "\n")) {
            assertThat(files.refused(name)).startsWith("`" + name + "` ").contains("name").doesNotContain(" @ ");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the user hears that the application may use a name")
    @CsvSource(delimiter = '~', value = {
            "unit Ticks { ^t = 1 } ~ Renamed in 1 file. Your application may use this name too; change it there"
                    + " as well.",
            "script { fn ^f() -> int = 1; } ~"})
    void namesTheApplication(@NotNull final String body, @Nullable final String notice) {
        try (RenameFixture files = RenameFixture.script(body + "\n")) {
            assertThat(files.rename("other")).isInstanceOfSatisfying(RenameResult.Edits.class,
                    edits -> assertThat(edits.notice()).isEqualTo(notice));
        }
    }

    @Test
    @DisplayName("a rename that is cancelled in any of its steps throws a cancellation")
    void cancelsEveryStep() {
        try (RenameFixture files = RenameFixture.open(
                "b.xini", "#xini 1\n#scripts allow\n#module base\nscript { pub fn ^f() -> int = 1; }\n",
                "a.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nk = ${ base::f() }\n",
                "c.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nk = ${ base::f() + 1 }\n")) {
            assertThat(files.renamed("g")).hasSize(3);
            final AtomicInteger polls = new AtomicInteger();
            files.rename("g", () -> polls.incrementAndGet() < 0);
            final int total = polls.get();
            assertThat(total).isGreaterThan(20);
            for (int trip = 0; trip < total; trip += Math.max(1, total / 100)) {
                final int last = trip;
                final AtomicInteger seen = new AtomicInteger();
                assertThatThrownBy(() -> files.rename("g", () -> seen.incrementAndGet() > last))
                        .as("cancelled after %d of %d", last, total).isInstanceOf(CancelledException.class);
            }
        }
    }

    @Test
    @DisplayName("two calls give the same answer")
    void answersTheSameTwice() {
        try (RenameFixture files = RenameFixture.script("script { fn ^f() -> int = 1; fn g() -> int = f(); }\n")) {
            assertThat(files.rename("h")).isNotNull().isEqualTo(files.rename("h"));
        }
    }
}
