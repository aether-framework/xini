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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ReadSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which key or section a path in a script names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ConfigurationPathTest {
    private static final String SERVER = """
            [server]
            port: int = 8080
            max-conn: int = 100
            fn twice(x: int) -> int = x * 2
            check positive = self.port > 0

            [server.tls]
            v = ${ %s }
            """;
    private static final String BOTH = """
            [x]
            a: int = 1
            [x.a]
            b: string = "two"
            [s]
            get: int = 1
            has: int = 2
            port: int = 3
            [plain]
            port: int = 4
            [t]
            v = ${ %s }
            """;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a path names the longest key or section and leaves the rest to its value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            super.port + 363                  | int
            root.server."max-conn" / 2        | int
            super.super.server.port           | int
            super.twice(super.port)           | int
            root.server.twice(1)              | int
            (root.server.twice)(1)            | int
            root.server                       | XINI2308 `Section` cannot be the type of a key
            self                              | XINI2308 `Section` cannot be the type of a key
            root                              | XINI2308 `Section` cannot be the type of a key
            super                             | XINI2308 `Section` cannot be the type of a key
            super.Port                        | XINI2501 there is no key or section `server.Port` ~ did you mean `port`?
            root.server.prot                  | XINI2501 there is no key or section `server.prot` ~ did you mean `port`?
            root.zzzzzz.a.b                   | XINI2501 there is no key or section `zzzzzz`
            root.server.zzzzzz(1)             | XINI2501 there is no key or section `server.zzzzzz`
            super.super.super.port            | XINI2503 `super` above the root section
            super.super.super                 | XINI2503 `super` above the root section
            self."a\\{1}"                      | XINI2512 a quoted path segment must be a plain string literal
            self."a\\q"                        | XINI2512 a quoted path segment must be a plain string literal
            root.server.positive              | XINI2507 `server.positive` is a `check`, not a value
            port + 1                          | XINI2201 `port` is not defined
            """)
    void serverPaths(@NotNull final String expression, @NotNull final String expected) {
        assertThat(KeyLoads.script(SERVER.formatted(expression)).verdict("server.tls.v"))
                .isEqualTo(expected.replace(" ~ ", " | "));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the longer path wins, parentheses end a path, and a key wins over a section method")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            root.x.a.b                        | string
            root.x.a                          | int
            (root.x.a).b                      | XINI2209 no field, method or unit `b` on type `int`
            root.x.a.c                        | XINI2209 no field, method or unit `c` on type `int`
            root.s.get                        | int
            root.s.get + root.s.has           | int
            root."x"."a"."b"                  | string
            root.'x'.a                        | int
            """)
    void overlappingPaths(@NotNull final String expression, @NotNull final String expected) {
        assertThat(KeyLoads.script(BOTH.formatted(expression)).verdict("t.v")).isEqualTo(expected);
    }

    @Test
    @DisplayName("a script in the root section reads root keys and has no section above it")
    void rootSection() {
        assertThat(KeyLoads.script("a: int = 1\nb: int = ${ self.a }\n").verdict("b")).isEqualTo("int");
        assertThat(KeyLoads.script("a: int = 1\nb: int = ${ super.a }\n").verdict("b"))
                .isEqualTo("XINI2503 `super` above the root section");
    }

    @Test
    @DisplayName("an included file does not see the keys of the file that includes it, but their values win")
    void visibleSet() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                only: int = 1
                shared = "text"
                up: int = ${ root.base_only }
                """, "base.xini", KeyLoads.ALLOW + """
                shared = 2
                base_only: int = 3
                down: int = ${ root.only }
                value = ${ root.shared }
                """);

        assertThat(loads.verdict("base.xini", "down")).isEqualTo("XINI2501 there is no key or section `only`");
        assertThat(loads.verdict("up")).isEqualTo("int");
        assertThat(loads.verdict("base.xini", "value")).isEqualTo("string");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a module path names the definition of that file")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            m::http.port                      | int
            m::root.http.port                 | int
            m::root."http"."port"             | int
            m::root.limit                     | string
            m::LONE                           | int
            m::http                           | XINI2308 `Section` cannot be the type of a key
            m::root                           | XINI2308 `Section` cannot be the type of a key
            m::http.prot                      | XINI2501 there is no key or section `http.prot` ~ did you mean `port`?
            m::root.here                      | XINI2501 there is no key or section `here`
            m::both                           | XINI2206 `m::both` is both an item and a key; write \
            `m::root.both` for the key
            m::root.both                      | int
            n::http.port                      | XINI2513 cannot find a type or module named `n` ~ \
            a module name comes from the `#module` line of an included file
            n::root.http.port                 | XINI2513 cannot find a type or module named `n` ~ \
            a module name comes from the `#module` line of an included file
            """)
    void modulePaths(@NotNull final String expression, @NotNull final String expected) {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                here: int = 1
                v = ${ %s }
                """.formatted(expression), "base.xini", """
                #xini 1
                #module m
                #scripts allow
                both: int = 1
                script {
                    pub const both: int = 2;
                    pub const limit: int = 3;
                    pub const LONE: int = 4;
                }
                [http]
                port: int = 80
                """.replace("both: int = 1\n", "both: int = 1\nlimit: string = \"x\"\n"));

        assertThat(loads.verdict("v")).isEqualTo(expected.replace(" ~ ", " | "));
    }

    @Test
    @DisplayName("every place of a body is searched for paths")
    void everyPlace() {
        final KeyLoads loads = KeyLoads.script("""
                a: int = 1
                b: string = "x"
                c: bool = true
                v: string = ${
                    let f = |x: int| x + root.a;
                    let s = "n \\{self.b} and \\{"deep \\{root.b}"}";
                    match (self.a) {
                        1 if self.c => s,
                        _ => "\\{f((root.a))}",
                    }
                }
                """);
        final ReadSet reads = loads.check("v").reads();

        assertThat(loads.verdict("v")).isEqualTo("string");
        assertThat(reads.sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("root.a", "self.b", "root.b", "self.a", "self.c", "root.a");
        assertThat(reads.sites().getFirst().target())
                .isEqualTo(new ConfigurationTarget.Key(loads.definition("root.xini", "a").path(), null));
    }

    @Test
    @DisplayName("a path into the library reads no key, whatever the keys and the sections are called")
    void libraryPathIsNoRead() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1.1
                #scripts allow
                clamp: int = 1
                a = ${ xini.prelude::clamp(5, 1, 3) }
                b = ${ xini.prelude::clamp(root.clamp, 1, 3) }
                [xini]
                prelude: int = 2
                """);

        assertThat(loads.check("a").reads().sites()).isEmpty();
        assertThat(loads.check("b").reads().sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("root.clamp");
    }

    @Test
    @DisplayName("a method or a unit behind a key is no part of the path")
    void pathEndsAtTheKey() {
        final KeyLoads loads = KeyLoads.script("""
                port: int = 1
                a = ${ root.port.to_string() }
                b = ${ self.port.ms }
                c = ${ root.keys().len() }
                """);

        assertThat(loads.check("a").reads().sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("root.port");
        assertThat(loads.check("b").reads().sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("self.port");
        assertThat(loads.check("c").reads().sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("root");
        assertThat(loads.check("c").reads().hasDynamicReads()).isTrue();
        assertThat(loads.check("a").reads().hasDynamicReads()).isFalse();
    }

    @Test
    @DisplayName("`self` with a receiver is the receiver, also in a closure and in an interpolation")
    void receiver() {
        final KeyLoads loads = KeyLoads.script("""
                a: int = 1
                v = ${
                    let f = |x: int| self.a + x;
                    "\\{self.a}\\{root.a}"
                }
                """);
        final KeyScript script = loads.keyScript("root.xini", "v");
        final Diagnostics diagnostics = Diagnostics.create();

        final ReadSet reads = new ReadCollector(loads.load().key().root(), null, true, false, loads.table(),
                loads.scopes(), diagnostics, Budget.builder().build(), 0, true)
                .collect(Objects.requireNonNull(script.node(), "node"));

        assertThat(reads.sites()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("root.a");
        assertThat(diagnostics.snapshot()).isEmpty();
    }

    @Test
    @DisplayName("an item has no section, so `self` and `super` are errors there")
    void items() {
        final KeyLoads loads = KeyLoads.script("a: int = 1\nv = ${ self.a + super.b + root.a }\n");
        final KeyScript script = loads.keyScript("root.xini", "v");
        final Diagnostics diagnostics = Diagnostics.create();

        final ReadSet reads = new ReadCollector(loads.load().key().root(), null, false, false, loads.table(),
                loads.scopes(), diagnostics, Budget.builder().build(), 0, true)
                .collect(Objects.requireNonNull(script.node(), "node"));

        assertThat(reads.sites()).hasSize(1);
        assertThat(diagnostics.snapshot())
                .extracting(found -> found.code().id() + " " + found.message().toPlainString())
                .containsExactly("XINI2502 `self` has no section here; items read keys through `root.`",
                        "XINI2502 `super` has no section here; items read keys through `root.`");
    }

    @Test
    @DisplayName("the walk stops when the load is cancelled")
    void cancellation() {
        final KeyLoads loads = KeyLoads.script("a: int = 1\nv = ${ " + "root.a + ".repeat(2_000) + "1 }\n");
        final KeyScript script = loads.keyScript("root.xini", "v");

        assertThatThrownBy(() -> new ReadCollector(loads.load().key().root(), null, false, false, loads.table(),
                loads.scopes(), Diagnostics.create(), Budget.builder().cancellation(() -> true).build(), 0, true)
                .collect(Objects.requireNonNull(script.node(), "node"))).isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("a bad path gives one diagnostic, whatever is done with it")
    void poisons() {
        final KeyLoads loads = KeyLoads.script("""
                a: int = 1
                v: string = ${
                    let x: int = root.qqqqqq.b.c + 1;
                    let y = root.wwwwww(x).z;
                    "\\{y}\\{x}"
                }
                """);

        assertThat(loads.verdict("v")).isEqualTo(
                "XINI2501 there is no key or section `qqqqqq`\nXINI2501 there is no key or section `wwwwww`");
    }

    @Test
    @DisplayName("a chain of 5,000 segments is followed on a small stack")
    void longChain() throws InterruptedException {
        assertThat(onSmallStack("[a]\nv: int = 1\n[t]\nw = ${ root" + ".a".repeat(5_000) + " }\n"))
                .startsWith("XINI2501 there is no key or section `a.a`");
    }

    @Test
    @DisplayName("5,000 nested parentheses do not overflow a small stack")
    void deepParentheses() throws InterruptedException {
        assertThat(onSmallStack("a: int = 1\n[t]\nw = ${ " + "(".repeat(5_000) + "root.a" + ")".repeat(5_000)
                + " }\n")).doesNotContain("XINI25");
    }

    /**
     * Checks {@code t.w} on a thread with a stack of 512 KiB.
     *
     * @param body text below the header
     * @return the verdict
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    private static String onSmallStack(@NotNull final String body) throws InterruptedException {
        final AtomicReference<String> verdict = new AtomicReference<>("no result");
        final KeyLoads loads = KeyLoads.script(body);
        final Thread thread = new Thread(null, () -> {
            try {
                verdict.set(loads.verdict("t.w"));
            } catch (final StackOverflowError | RuntimeException failure) {
                verdict.set(failure.toString());
            }
        }, "small-stack", 512 * 1_024);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000);
        assertThat(thread.isAlive()).isFalse();
        return verdict.get();
    }

    @Test
    @DisplayName("a wide section offers the nearest name")
    void manyCandidates() {
        final StringBuilder text = new StringBuilder("[w]\n");
        for (int index = 0; index < 1_000; index++) {
            text.append("key").append(index).append(" = 1\n");
        }
        final KeyLoads loads = KeyLoads.script(text + "[t]\nw = ${ root.w.KEY999 }\n");

        assertThat(loads.verdict("t.w"))
                .isEqualTo("XINI2501 there is no key or section `w.KEY999` | did you mean `key999`?");
        assertThat(List.of(loads.diagnostics("root.xini", "t.w"))).hasSize(1);
    }
}
