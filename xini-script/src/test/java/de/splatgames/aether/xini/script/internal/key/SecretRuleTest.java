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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every way out of a secret is closed: a script that reads a {@code secret} key says {@code secret}
 * itself, a secret function writes secret keys only, and a lookup by name is left to the run time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SecretRuleTest {

    /**
     * Header of a root file that includes a module.
     */
    private static final String ROOT = "#xini 1\n#include 'base.xini'\n#scripts allow\n";
    /**
     * Header of the module.
     */
    private static final String BASE = "#xini 1\n#module base\n#scripts allow\n";
    /**
     * Warnings that a row may give besides the rule under test.
     */
    private static final Set<String> WARNINGS = Set.of("XINI2801", "XINI2802", "XINI2610", "XINI2808");

    /**
     * Loads one row.
     *
     * @param root text of the root file, {@code #} for a line break
     * @param base text of the module, empty or {@code null} for none
     * @param word what stands for {@code %s}
     * @return the load
     */
    @NotNull
    private static KeyLoads load(@NotNull final String root, @Nullable final String base,
                                 @NotNull final String word) {
        final String own = root.replace("%s", word).replace('#', '\n') + "\n";
        return base == null || base.isEmpty() ? KeyLoads.script(own)
                : KeyLoads.files("root.xini", ROOT + own, "base.xini", BASE + base.replace('#', '\n') + "\n");
    }

    /**
     * Lists the reports of a load that are errors of the scripts.
     *
     * @param loads the load
     * @return the lines, warnings left out
     */
    @NotNull
    private static List<String> errors(@NotNull final KeyLoads loads) {
        return loads.checked().stream().filter(line -> !WARNINGS.contains(line.substring(0, 8))).toList();
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("every way out of a secret is refused without the word and accepted with it")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            r ~ secret pw = "x"#%sr = ${ self.pw } ~ ~ XINI2506
            s.r ~ secret pw = "x"#[s]#%sr = ${ super.pw } ~ ~ XINI2506
            s.r ~ [a]#secret pw = "x"#[s]#%sr = ${ root.a.pw } ~ ~ XINI2506
            r ~ %sr = ${ base::pw } ~ secret pw = "x" ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ "\\{self.pw}" } ~ ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ if self.pw == "" { 1 } else { 2 } } ~ ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ match self.pw { "a" => 1, _ => 2 } } ~ ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ let mut n = 0; for x in [self.pw] { n += 1; } n } ~ ~ XINI2506
            r ~ script { fn f(x: string) -> int = 1; }#secret pw = "x"#%sr = ${ f(self.pw) } ~ ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ let x = self.pw; 1 } ~ ~ XINI2506
            r ~ local secret pw = "x"#%sr = ${ self.pw } ~ ~ XINI2506
            r ~ pw = "y"#%sr = ${ self.pw } ~ secret pw = "x" ~ XINI2506
            s.r ~ [s]#%sr = ${ self.pw } ~ secret [s]#pw = "x" ~ XINI2506
            r ~ script { fn f() -> string = root.pw; }#secret pw = "x"#%sr = ${ f() } ~ ~ XINI2506
            r ~ script { struct P { x: int } impl P { fn m(self) -> string = root.pw; } }#secret pw = "x"#%sr = ${ P \
            { x: 1 }.m() } ~ ~ XINI2506
            r ~ script { struct P { x: int } impl P { fn m() -> string = root.pw; } }#secret pw = "x"#%sr = ${ \
            P::m() } ~ ~ XINI2506
            r ~ script { fn f(n: int) -> string = if n == 0 { root.pw } else { f(n - 1) }; }#secret pw = "x"#%sr = \
            ${ f(3) } ~ ~ XINI2506
            r ~ script { fn f() -> string = root.pw; }#secret pw = "x"#%sr = ${ let g = f; g() } ~ ~ XINI2506
            r ~ script { fn f() -> fn() -> string = || root.pw; }#secret pw = "x"#%sr = ${ f()() } ~ ~ XINI2506
            r ~ script { fn call(g: fn() -> string) -> string = g(); }#secret pw = "x"#%sr = ${ call(|| self.pw) } ~ \
            ~ XINI2506
            r ~ script { struct B { v: string } }#secret pw = "x"#%sr = ${ B { v: self.pw }.v } ~ ~ XINI2506
            r ~ secret pw = "x"#%sr = ${ [self.pw].len() } ~ ~ XINI2506
            r ~ secret fn f() -> string = "x"#%sr = ${ let g = self.f; g() } ~ ~ XINI2506
            r ~ secret fn f() -> string = "x"#%sr = ${ self.f() } ~ ~ XINI2506
            r ~ %sfn r() -> string = self.pw ~ secret pw = "x"#secret fn r() -> string = "a" ~ XINI2506
            r ~ secret pw = "x"#%sfn r() -> string = self.pw ~ ~ XINI2506
            r ~ secret pw = "x"#%smut fn r() { let x = self.pw; } ~ ~ XINI2506
            k ~ %sk = 0#secret mut fn a() { self.k = 1; } ~ ~ XINI2607
            k ~ %sk = 0#mut fn put(v: int) { self.k = v; }#secret mut fn a() { self.put(1); } ~ ~ XINI2607
            k ~ secret pw = "x"#%sk = 0#secret mut fn a() { if self.pw == "" { self.k = 1; } } ~ ~ XINI2607
            k ~ %sk = ""#mut fn put(v: string) { self.k = v; }#secret pw = "x"#secret mut fn a() { \
            self.put(self.pw); } ~ ~ XINI2607
            """)
    void closesEveryWay(@NotNull final String path, @NotNull final String root, @Nullable final String base,
                        @NotNull final String code) {
        final List<String> open = errors(load(root, base, ""));
        final KeyLoads closed = load(root, base, "secret ");

        assertThat(open).as("without the word").hasSize(1).allMatch(line -> line.startsWith(code + " "));
        assertThat(errors(closed)).as("with the word").isEmpty();
        assertThat(closed.reportedBug()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("what reads no secret value needs no word")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            script { const C: int = 1; }#secret pw = "x"#r = ${ C }
            secret pw = "x"#r = ${A}
            secret [s]#pw = "x"#[t]#r = ${ root.s.keys().len() }
            secret pw = "x"#r = ${ let s = "pw"; s.len() }
            script { extern fn f(x: string) -> int; }#secret pw = "x"#secret r = ${ host::f(self.pw) }
            secret pw = "x"#mut fn w() { self.pw = "y"; }
            """)
    void needsNoWord(@NotNull final String root) {
        assertThat(errors(load(root, "", ""))).filteredOn(line -> line.startsWith("XINI2506")
                || line.startsWith("XINI2607")).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a lookup by name is left to the run time and counts as a dynamic read")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            r ~ secret pw = "x"#r = ${ match self.get("pw") { Some(_) => 1, None => 0 } }
            r ~ secret pw = "x"#r = ${ match self.get("p" + "w") { Some(_) => 1, None => 0 } }
            r ~ script { fn g(s: Section) -> int = match s.get("pw") { Some(_) => 1, None => 0 }; }#secret pw = \
            "x"#r = ${ g(self) }
            """)
    void lookupsAreDynamic(@NotNull final String path, @NotNull final String root) {
        final KeyLoads loads = load(root, "", "");

        assertThat(errors(loads)).isEmpty();
        assertThat(loads.effects().of(loads.definition("root.xini", path)))
                .isEqualTo(new EffectSet(false, true, false, false, false));
    }

    @Test
    @DisplayName("a ring of items that reaches a secret gives each entering script one report with the shortest chain")
    void ringOfItems() {
        final String items = """
                fn a() -> string = b();
                fn b() -> string = c();
                fn c() -> string = if true { root.pw } else { d() };
                fn d() -> string = a();
                """;
        final String keys = "secret pw = \"x\"\nu = ${ a() }\nv = ${ d() }\n";
        final List<String> forward = errors(KeyLoads.script("script {\n" + items + "}\n" + keys));
        final List<String> backward = errors(KeyLoads.script("script {\n" + String.join("\n",
                items.lines().toList().reversed()) + "\n}\n" + keys));

        assertThat(forward).containsExactly(
                "XINI2506 this value is derived from the secret `pw`; mark it `secret` | write `secret` before `u`"
                        + " | `u` uses `a()` (a()) | `a()` uses `b()` (b()) | `b()` uses `c()` (c())"
                        + " | `c()` reads the secret `pw` (root.pw)",
                "XINI2506 this value is derived from the secret `pw`; mark it `secret` | write `secret` before `v`"
                        + " | `v` uses `d()` (d()) | `d()` uses `a()` (a()) | `a()` uses `b()` (b()) | `b()` uses"
                        + " `c()` (c()) | `c()` reads the secret `pw` (root.pw)");
        assertThat(backward).isEqualTo(forward);
    }

    @Test
    @DisplayName("a direct read is reported at the first secret and names the others in one note")
    void directReads() {
        assertThat(KeyLoads.script("secret [s]\na = \"1\"\nb = \"2\"\nc = \"3\"\n[t]\n"
                + "v = ${ root.s.b + root.s.a + root.s.b + root.s.c }\n").checked().stream()
                .filter(line -> !line.startsWith("XINI2610")).toList())
                .containsExactly("XINI2506 this value is derived from the secret `s.b`; mark it `secret`"
                        + " | it also reads these secrets: `s.a`, `s.c` | write `secret` before `v`"
                        + " | the secret is read here (root.s.b)");
    }

    @Test
    @DisplayName("a mark of another file does not count, a header of the own file does, and a check is exempt")
    void whoMustSayIt() {
        final KeyLoads loads = KeyLoads.files("root.xini", ROOT + "secret [s]\nv = ${ self.pw }\n"
                + "check ok = self.pw != \"\"\n", "base.xini", BASE + "[s]\npw = \"x\"\nw = ${ self.pw }\n");

        assertThat(errors(loads)).hasSize(1).allMatch(line -> line.startsWith("XINI2506 ")
                && line.endsWith("write `secret` before `w` | the secret is read here (self.pw)"));
        assertThat(loads.effects().declaresSecret(loads.definition("root.xini", "s.v"))).isTrue();
        assertThat(loads.effects().declaresSecret(loads.definition("base.xini", "s.w"))).isFalse();
        assertThat(loads.effects().of(loads.definition("root.xini", "s.ok")).readsSecret()).isTrue();
    }

    @Test
    @DisplayName("a secret function that calls a helper which writes an open key is reported at the call")
    void helperWritesOpen() {
        assertThat(errors(KeyLoads.script("k = 0\nmut fn put(v: int) { self.k = v; }\n"
                + "secret mut fn a() { self.put(1); }\n")))
                .containsExactly("XINI2607 a secret function can only write `secret` keys"
                        + " | mark the called function `secret`, or do not call it here"
                        + " | this `mut fn` writes a key that is not `secret` (self.put)"
                        + " | the key that is not `secret` is written here (self.k = v;)");
    }

    @Test
    @DisplayName("a secret helper passes no open write on: it has its own report")
    void secretHelperStops() {
        final KeyLoads loads = KeyLoads.script("k = 0\nsecret mut fn put(v: int) { self.k = v; }\n"
                + "mut fn mid() { self.put(1); }\nsecret mut fn a() { self.mid(); }\n");

        assertThat(errors(loads)).filteredOn(line -> line.startsWith("XINI2607")).hasSize(1)
                .allMatch(line -> line.contains("(self.k = v;)"));
        assertThat(errors(loads)).filteredOn(line -> line.startsWith("XINI2506")).hasSize(1)
                .allMatch(line -> line.contains("before `mut fn`"));
        assertThat(loads.effects().of(loads.definition("root.xini", "mid")).writesOpen()).isFalse();
        assertThat(loads.effects().of(loads.definition("root.xini", "put")).writesOpen()).isTrue();
    }

    @Test
    @DisplayName("no new report and no text form shows four characters of a secret value or of a secret literal")
    void markerStays() {
        final Random random = new Random();
        final StringBuilder letters = new StringBuilder();
        for (int index = 0; index < 12; index++) {
            letters.append("BCDFGHJKMPQRTVWZ".charAt(random.nextInt(16)));
        }
        final String marker = letters.toString();
        final String text = KeyLoads.ALLOW + """
                secret pw = "%1$s"
                k = ""
                secret final fn f() -> string = "%1$s" + self.pw
                secret mut fn a() { self.k = "%1$s"; }
                secret mut fn b() { self.pw = "%1$s"; }
                v = ${ self.pw + "x" }
                secret [s]
                final w = ${ "%1$s" }
                """.formatted(marker);
        final KeyLoads loads = KeyLoads.files("root.xini", text);
        final StringBuilder all = new StringBuilder();
        for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK,
                loads.load().key(), Accumulator.DIAGNOSTICS)) {
            all.append(diagnostic.message().toPlainString()).append('\n');
            diagnostic.notes().forEach(note -> all.append(note.message().toPlainString()).append('\n'));
            diagnostic.labels().forEach(label -> all.append(label.message() == null ? ""
                    : Objects.requireNonNull(label.message()).toPlainString()).append('\n'));
        }
        all.append(loads.effects());
        for (final String path : List.of("f", "a", "b", "v", "s.w")) {
            all.append(loads.load().evaluator().get(KeyQueries.KEY_EFFECTS, loads.definition("root.xini", path)));
        }
        final FileEntries entries = loads.load().evaluator().get(XiniModelQueries.FILE_ENTRIES,
                loads.file("root.xini"));
        final StringBuilder shown = new StringBuilder(text);
        for (final Span range : entries.maskedRanges().reversed()) {
            shown.delete(range.start(), range.end());
        }

        assertThat(loads.checked()).extracting(line -> line.substring(0, 8))
                .contains("XINI2506", "XINI2607", "XINI2610", "XINI2808");
        for (int start = 0; start + 4 <= marker.length(); start++) {
            final String window = marker.substring(start, start + 4);
            assertThat(all.toString()).as(window).doesNotContain(window);
            assertThat(shown.toString()).as(window).doesNotContain(window);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a secret word on any duplicate of a path in one file keeps the path secret")
    @ValueSource(strings = {"secret k = 1\nk = 2\n", "k = 1\nsecret k = 2\n"})
    void duplicateKeepsSecret(@NotNull final String text) {
        final KeyLoads loads = KeyLoads.script(text);

        assertThat(loads.table().definition(XiniPath.parse("k"), null)).isNotNull().extracting(placed ->
                placed.item().secret()).isEqualTo(true);
        assertThat(loads.check("k").type().hasError()).isFalse();
    }
}
