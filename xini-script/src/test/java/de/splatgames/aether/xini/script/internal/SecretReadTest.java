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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every read of a secret key is marked, and that no secret value leaves the model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SecretReadTest {
    private static final String MARKER = "hunter2marker";

    /**
     * Lists the marked reads of {@code v} as source text.
     *
     * @param loads the load
     * @param file file that defines {@code v}
     * @return the paths
     */
    @NotNull
    private static List<String> secrets(@NotNull final KeyLoads loads, @NotNull final String file) {
        return loads.check(file, "v").secretReads().stream().map(site -> loads.text(file, site.span())).toList();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a read in one file is marked")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            secret k: string = "x"              | self.k                        | self.k
            secret k = "x"                      | self.k                        | self.k
            secret "k y" = "x"                  | root."k y"                    | root."k y"
            secret k = "x"                      | "a \\{self.k} b"                | self.k
            secret k = "x"                      | ^{ let f = || root.k; f() }^     | root.k
            secret k: Nope = "x"                | self.k                        | self.k
            secret k: string = ${ "x" }         | self.k                        | self.k
            secret k = ${ "x" }                 | self.k                        | self.k
            secret required k: string           | self.k                        | self.k
            secret fn k() -> string = "x"       | self.k()                      | self.k
            secret fn k() -> string = "x"       | { let f = self.k; f() }       | self.k
            local secret k = "x"                | self.k                        | self.k
            secret k = "x"                      | { let s = self; 1 }           | none
            k = "x"                             | self.k                        | none
            """)
    void oneFile(@NotNull final String line, @NotNull final String expression, @NotNull final String expected) {
        final KeyLoads loads = KeyLoads.script(line + "\nv: string = ${ " + expression + " }\n");

        assertThat(String.join(",", secrets(loads, "root.xini"))).isEqualTo(expected.equals("none") ? "" : expected);
    }

    @ParameterizedTest(name = "below: {0}, above: {1}")
    @DisplayName("a read is marked when any file marks the key, wherever the script stands")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            secret k = "a"                    | k = "b"
            k = "a"                           | secret k = "b"
            secret final k = "a"              | k = "b"
            final k = "a"                     | secret k = "b"
            secret k: int = 1                 | k = "not a number"
            k: int = 1                        | secret k = "not a number"
            secret k = ${ "a" }               | k = "b"
            k = "a"                           | secret k = ${ "b" }
            secret fn k() -> string = "a"     | k = "b"
            k = "a"                           | secret fn k() -> string = "b"
            secret k = "a"                    | override fn k() -> string = "b"
            secret required k: string         | k = "b"
            """)
    void twoFiles(@NotNull final String below, @NotNull final String above) {
        for (final String path : List.of("root.k", "base::k")) {
            final KeyLoads loads = KeyLoads.files("root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\n"
                    + above + "\nv = ${ " + path + " }\n", "base.xini", "#xini 1\n#module base\n#scripts allow\n"
                    + below + "\n");

            assertThat(secrets(loads, "root.xini")).as(path).containsExactly(path);
        }
        final KeyLoads loads = KeyLoads.files("root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\n"
                + above + "\n", "base.xini", "#xini 1\n#module base\n#scripts allow\n" + below
                + "\nv = ${ self.k }\n");

        assertThat(secrets(loads, "base.xini")).containsExactly("self.k");
    }

    @Test
    @DisplayName("a secret section marks what any file writes into it")
    void secretSection() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                v = ${ "\\{root.db.user}\\{root.db.host}\\{base::db.user}" }
                [db]
                host = "h"
                """, "base.xini", "#xini 1\n#module base\nsecret [db]\nuser = \"u\"\n");

        assertThat(secrets(loads, "root.xini")).containsExactly("root.db.user", "root.db.host", "base::db.user");
    }

    @Test
    @DisplayName("an INI file that overrides a secret key does not remove the mark")
    void iniOverride() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #include 'old.ini'
                #scripts allow
                v = ${ root.db.pw }
                """, "base.xini", "#xini 1\n[db]\nsecret pw = \"a\"\n", "old.ini", "[db]\npw=b\n");

        assertThat(secrets(loads, "root.xini")).containsExactly("root.db.pw");
    }

    @Test
    @DisplayName("a local key of one file marks no public key of the same path in another file")
    void localIsItsOwn() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                k = "b"
                v = ${ root.k }
                """, "base.xini", KeyLoads.ALLOW + "local secret k = \"a\"\nv = ${ self.k }\n");

        assertThat(secrets(loads, "root.xini")).isEmpty();
        assertThat(secrets(loads, "base.xini")).containsExactly("self.k");
    }

    @Test
    @DisplayName("a section value is not marked but counts as a dynamic read")
    void sections() {
        final KeyLoads loads = KeyLoads.script("""
                [db]
                secret pw = "x"
                [t]
                v = ${ let s = root.db; 1 }
                """);
        final CheckedScript script = loads.check("t.v");

        assertThat(script.reads().sites()).hasSize(1);
        assertThat(script.secretReads()).isEmpty();
        assertThat(script.reads().hasDynamicReads()).isTrue();
    }

    @Test
    @DisplayName("the value of a secret key stands in no diagnostic and in no text form")
    void noValueLeaves() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                secret k: int = "%1$s"
                secret u = "%1$s"
                secret d = "%1$s"
                v: int = ${ self.k + self.u + base::u + root.nope }
                w: boolean = ${ match self.u { "a" => 1, } }
                """.formatted(MARKER), "base.xini", "#xini 1\n#module base\nsecret u = \"" + MARKER + "\"\n");
        final StringBuilder all = new StringBuilder();
        for (final String path : List.of("v", "w")) {
            final CheckedScript script = loads.check(path);
            all.append(script).append(script.body()).append(script.body().body()).append(script.reads())
                    .append(script.facts());
            for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.CHECKED_KEY,
                    loads.definition("root.xini", path), Accumulator.DIAGNOSTICS)) {
                all.append(diagnostic).append(diagnostic.message().toPlainString()).append(diagnostic.notes())
                        .append(diagnostic.labels());
            }
        }
        all.append(loads.table()).append(loads.table().files()).append(loads.keyScript("root.xini", "v"));

        assertThat(all).hasSizeGreaterThan(200).doesNotContain(MARKER);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no diagnostic of a secret script quotes a literal of it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            int               | 99999999999991                                         | 99999999999991  | XINI2303
            u8                | -12345                                                 | 12345           | XINI2303
            int               | 1234567.5                                              | 1234567         | XINI2301
            int?              | 1234567                                                | 1234567         | XINI2301
            int               | { let x: u8 = 99123; 1 }                               | 99123           | XINI2303
            int               | { let x = 99999999999999999999 + 1; x }                | 999999999999999 | XINI2303
            int               | { let x: char = "hunter2marker"; 1 }                   | 13              | XINI2322
            double            | 98765d                                                 | 98765           | XINI1023
            int               | match 3 { 98765..=12345 => 1, _ => 2 }                 | 98765           | XINI2406
            int               | match "a" { "hunter2marker" => 1 }                     | hunter2marker   | XINI2401
            int               | match 3 { 0..=98765 => 1 }                             | 98766           | XINI2401
            int               | match true { true => "hunter2marker", false => 1 }     | hunter2marker   | XINI2301
            string            | "C:\\new hunter2marker"                                | new             | any
            string            | "\\q hunter2marker"                                    | hunter2marker   | XINI1001
            Map<string, int>  | #{ "hunter2marker": "x" }                              | hunter2marker   | any
            int               | 1 "hunter2marker"                                      | hunter2marker   | any
            int               | { let 98765 = 1; 1 }                                   | 98765           | any
            int               | 98765 98765                                            | 98765           | any
            int               | { let x: int = "hunter2marker" 98765; x }              | hunter2marker   | any
            int               | -"hunter2marker"                                       | hunter2marker   | any
            int               | 98765abc                                               | 98765           | any
            int               | 0x1fffffffff                                           | 1fffffffff      | any
            char              | 'hunter2marker'                                        | hunter2marker   | any
            duration          | 98765m                                                 | 98765           | any
            u8                | 98765m                                                 | 98765           | any
            """)
    void noLiteralLeaves(@NotNull final String type, @NotNull final String script, @NotNull final String marker,
                         @NotNull final String code) {
        for (final String modifiers : List.of("secret ", "local secret ")) {
            final KeyLoads loads = KeyLoads.script(modifiers + "v: " + type + " = ${ " + script + " }\n");
            final StringBuilder all = new StringBuilder();
            for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.CHECKED_KEY,
                    loads.definition("root.xini", "v"), Accumulator.DIAGNOSTICS)) {
                all.append(diagnostic).append(diagnostic.message()).append(diagnostic.message().toPlainString())
                        .append(diagnostic.notes()).append(diagnostic.labels()).append('\n');
            }

            assertThat(all.toString()).doesNotContain(marker);
            if (!code.equals("any")) {
                assertThat(all.toString()).contains(code);
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no diagnostic and no text form of a secret function or check quotes a literal of it")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            f     | secret fn f() -> int = 99999999999991                     | XINI2303
            f     | secret fn f() -> int { let x: u8 = 99123; 99999999999991 } | XINI2303
            f     | secret fn f() -> int = match "a" { "99999999999991" => 1 } | XINI2401
            s.f   | secret [s]#fn f() -> int = 99999999999991                 | XINI2303
            s.ok  | secret [s]#check ok = 99999999999991 == "a"              | XINI2302
            """)
    void functionsAndChecks(@NotNull final String path, @NotNull final String text, @NotNull final String code) {
        final KeyLoads loads = KeyLoads.script(text.replace('#', '\n') + "\n");
        final StringBuilder all = new StringBuilder().append(loads.check(path)).append(loads.check(path).body());
        for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.CHECKED_KEY,
                loads.definition("root.xini", path), Accumulator.DIAGNOSTICS)) {
            all.append(diagnostic).append(diagnostic.message().toPlainString()).append(diagnostic.notes())
                    .append(diagnostic.labels());
        }

        assertThat(loads.problems()).isNotEmpty().allSatisfy(line -> assertThat(line).doesNotContain("9999999"));
        assertThat(all.toString()).contains(code).doesNotContain("9999999", "99123");
    }

    @Test
    @DisplayName("a script of a secret section is secret, a script of another key still quotes its literals")
    void onlySecretScripts() {
        final KeyLoads loads = KeyLoads.script("""
                secret k = "x"
                v: int = ${ 99999999999991 }
                w: string = ${ { let n: int = 99999999999991; self.k } }
                secret [s]
                v: int = ${ 99999999999991 }
                """);

        assertThat(loads.verdict("v")).startsWith("XINI2303 ").contains("99999999999991");
        assertThat(loads.verdict("w")).startsWith("XINI2303 ").contains("99999999999991");
        assertThat(loads.verdict("s.v")).startsWith("XINI2303 ").doesNotContain("99999999999991");
    }

    @Test
    @DisplayName("a read inside nested closures and interpolations is marked")
    void closures() {
        final KeyLoads loads = KeyLoads.script("""
                secret k: string = "x"
                v = ${
                    let f = |x: string| { let g = || "\\{self.k}\\{x}"; g() };
                    f(root.k)
                }
                """);

        assertThat(secrets(loads, "root.xini")).containsExactlyInAnyOrder("self.k", "root.k");
    }

    @ParameterizedTest
    @CsvSource({"INI_1, self.pw", "WINDOWS, self.pw|self.PW"})
    @DisplayName("a spelling that differs in case is a key of its own, and masked where the profile ignores case")
    void caseDiffers(@NotNull final XiniProfile profile, @NotNull final String expected) {
        final ScriptLoads.Load load = ScriptLoads.files(Map.of("root.xini", """
                #xini 1
                #include 'old.ini'
                #scripts allow
                [db]
                secret pw = "a"
                v = ${ "\\{self.pw}\\{self.PW}" }
                """, "old.ini", "[db]\nPW=b\npw=c\n"), "root.xini");
        final QueryEvaluator evaluator = QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, load.key(),
                Objects.requireNonNull(load.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, load.key()),
                        "options").withProfile(profile)).build();
        final KeyLoads loads = new KeyLoads(new ScriptLoads.Load(load.key(), evaluator));

        assertThat(loads.check("db.v").secretReads()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly(expected.split("\\|"));
        assertThat(loads.check("db.v").reads().sites()).hasSize(2);
    }
}
