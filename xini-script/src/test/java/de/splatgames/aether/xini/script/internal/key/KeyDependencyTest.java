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

import de.splatgames.aether.xini.script.KeyDependencies;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.graph.TypeOrder;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the types that computed values take from each other, and the cycles between them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
class KeyDependencyTest {

    /**
     * Writes values that each read the next one; the last one is 1.
     *
     * @param count number of values, named {@code k0} and so on
     * @param annotation text between a name and its value
     * @return the lines
     */
    @NotNull
    private static String chain(final int count, @NotNull final String annotation) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            text.append('k').append(index).append(annotation).append(" = ${ ")
                    .append(index + 1 < count ? "root.k" + (index + 1) : "1").append(" }\n");
        }
        return text.toString();
    }

    /**
     * Lists the paths of definitions.
     *
     * @param definitions the definitions
     * @return the dotted paths in order
     */
    @NotNull
    private static List<String> paths(@NotNull final List<KeyDefinition> definitions) {
        return definitions.stream().map(definition -> definition.path().toString()).toList();
    }

    /**
     * Runs a task on a thread with a small stack.
     *
     * @param task the task
     * @throws InterruptedException if the test is interrupted
     */
    private static void onSmallStack(@NotNull final Runnable task) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                task.run();
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "small stack", 1024 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(100));
        assertThat(thread.isAlive()).as("the thread ended in time").isFalse();
        assertThat(failure.get()).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value without a declared type has the type of its script, also through other such values")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            1                        ~ int
            "a"                      ~ string
            [1L]                     ~ List<long>
            if true { Some(1) } else { None } ~ int?
            { let s = root.gone; s } ~ error
            """)
    void inferred(@NotNull final String script, @NotNull final String type) {
        for (final List<String> order : List.of(List.of("a", "b", "c"), List.of("c", "b", "a"))) {
            final KeyLoads loads = KeyLoads.script("a = ${ self.b }\nb = ${ root.c }\nc = ${ " + script + " }\n");

            for (final String path : order) {
                assertThat(loads.check(path).type().hasError()).as(path).isEqualTo(type.equals("error"));
                if (!type.equals("error")) {
                    assertThat(loads.verdict(path)).as(path).isEqualTo(type);
                }
            }
            assertThat(loads.problems()).hasSize(type.equals("error") ? 1 : 0);
        }
    }

    @Test
    @DisplayName("256 values in a row find their types from the deep end beside 16 levels of includes")
    void longestChain() throws InterruptedException {
        final List<String> files = new ArrayList<>();
        files.add("root.xini");
        files.add("#xini 1\n#include 'f1.xini'\n#scripts allow\n" + chain(256, ""));
        for (int level = 1; level <= 15; level++) {
            files.add("f" + level + ".xini");
            files.add("#xini 1\n" + (level < 15 ? "#include 'f" + (level + 1) + ".xini'\n" : "") + "x" + level
                    + " = 1\n");
        }
        onSmallStack(() -> {
            final KeyLoads loads = KeyLoads.files(files.toArray(String[]::new));

            assertThat(loads.verdict("k0")).isEqualTo("int");
            assertThat(loads.problems()).isEmpty();
        });
    }

    @Test
    @DisplayName("one value more is one error for the load, at the value that is too much")
    void tooLong() throws InterruptedException {
        onSmallStack(() -> {
            for (final int count : List.of(257, 300)) {
                final KeyLoads loads = KeyLoads.script(chain(count, "") + "z = ${ root.k0 }\n");

                assertThat(loads.problems()).hasSize(1).first().asString().startsWith("XINI0040 ").contains("256");
                assertThat(loads.check("k" + (count - 256)).type()).hasToString("int");
                assertThat(loads.check("z").type().hasError()).isTrue();
            }
            assertThat(KeyLoads.script(chain(400, ": int")).problems()).as("with declared types").isEmpty();
        });
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the report of a chain that is too long names the other values right behind it, whoever asks first")
    @CsvSource(delimiter = '~', nullValues = "-", textBlock = """
            a         ~ -
            a b       ~ this also applies to `b`
            b a       ~ this also applies to `a`
            a b c d e f ~ this also applies to `b`, `c`, `d`, `e`, `f`
            h g f e d c b a ~ this also applies to `g`, `f`, `e`, `d`, `c` and 2 more
            """)
    void behindLongChain(@NotNull final String names, @Nullable final String note) {
        final StringBuilder readers = new StringBuilder();
        for (final String name : names.split(" ", -1)) {
            readers.append(name).append(" = ${ root.k0 }\n");
        }
        final String text = readers + chain(256, "") + "far = ${ root.a }\n";
        for (final String first : List.of("k255", "a", "far", names.substring(names.length() - 1))) {
            final KeyLoads loads = KeyLoads.script(text);
            loads.check(first);

            assertThat(loads.problems()).as("asked for " + first).singleElement().asString()
                    .startsWith("XINI0040 ")
                    .endsWith(" | declare the type of this key" + (note == null ? "" : " | " + note));
        }
    }

    @Test
    @DisplayName("the values behind a chain that is too long are named in the order of the files")
    void behindLongChainInFiles() {
        final KeyLoads loads = KeyLoads.files("root.xini",
                "#xini 1\n#include 'base.xini'\n#scripts allow\nr = ${ base::k0 }\nq = ${ base::k0 }\n", "base.xini",
                "#xini 1\n#module base\n#scripts allow\ny = ${ root.k0 }\nx = ${ root.k0 }\n" + chain(256, ""));

        assertThat(loads.problems()).singleElement().asString().startsWith("XINI0040 ")
                .endsWith("this also applies to `x`, `r`, `q`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the report of a cycle names what else needs itself through a part of it")
    @CsvSource(delimiter = '~', textBlock = """
            a = ${ root.b + root.c }#b = ${ root.a }#c = ${ root.a } ~ `a` -> `b` -> `a` ~ `c`
            a: int = ${ root.b + root.c }#b: int = ${ root.a }#c: int = ${ root.a }#d: int = ${ root.c } \
            ~ `a` -> `b` -> `a` ~ `c`
            a: int = ${ root.b + root.c + root.d + root.e + root.f + root.g + root.h + root.i }#b: int = ${ root.a }\
            #i: int = ${ root.a }#h: int = ${ root.a }#g: int = ${ root.a }#f: int = ${ root.a }#e: int = ${ root.a }\
            #d: int = ${ root.a }#c: int = ${ root.a } ~ `a` -> `b` -> `a` ~ `i`, `h`, `g`, `f`, `e` and 2 more
            script { const A: int = B + C; const B: int = A; const C: int = A; } ~ `A` -> `B` -> `A` ~ `C`
            a: int = ${ root.b + f() }#b: int = ${ root.a }#script { fn f() -> int = root.a; } \
            ~ `a` -> `b` -> `a` ~ `f()`
            """)
    void joinedCycles(@NotNull final String text, @NotNull final String ring, @NotNull final String others) {
        assertThat(KeyLoads.script(text.replace('#', '\n') + "\n").problems()).singleElement().asString()
                .startsWith("XINI2505 cycle between computed values: " + ring
                        + " | also in a cycle with these: " + others + " | `");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value that needs itself is an error that shows the way once")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            a = ${ self.a } ~ `a` -> `a` | `a` needs `a` (self.a)
            a: int = ${ self.b + 1 }#b: int = ${ self.a + 1 } ~ `a` -> `b` -> `a` | `a` needs `b` (self.b) \
            | `b` needs `a` (self.a)
            a = ${ self.b + 1 }#b = ${ self.a + 1 } ~ `a` -> `b` -> `a` | `a` needs `b` (self.b) \
            | `b` needs `a` (self.a)
            a = ${ if self.f { self.b } else { 1 } }#b = ${ if self.f { 2 } else { self.a } }#f = true \
            ~ `a` -> `b` -> `a` | `a` needs `b` (self.b) | `b` needs `a` (self.a)
            a = ${ self.b }#b: int = ${ self.c }#c: int = ${ self.a } ~ `a` -> `b` -> `c` -> `a` \
            | `a` needs `b` (self.b) | `b` needs `c` (self.c) | `c` needs `a` (self.a)
            z: int = ${ self.f() }#fn f() -> int = self.z ~ `z` -> `f()` -> `z` | `z` needs `f()` (self.f) \
            | `f()` needs `z` (self.z)
            fn f() -> int = self.z#z: int = ${ self.f() } ~ `z` -> `f()` -> `z` | `z` needs `f()` (self.f) \
            | `f()` needs `z` (self.z)
            script { fn g() -> int = root.z; }#z = ${ g() } ~ `z` -> `g()` -> `z` | `z` needs `g()` (g()) \
            | `g()` needs `z` (root.z)
            script { fn g() -> int = h(); fn h() -> int = root.z; }#z = ${ [1].map(|x| g()).len() } \
            ~ `z` -> `g()` -> `h()` -> `z` | `z` needs `g()` (g()) | `g()` needs `h()` (h()) \
            | `h()` needs `z` (root.z)
            script { struct P { x: int } impl P { fn m(self) -> int = root.z; } }#z = ${ P { x: 1 }.m() } \
            ~ `z` -> `P::m()` -> `z` | `z` needs `P::m()` (P { x: 1 }.m()) | `P::m()` needs `z` (root.z)
            """)
    void cycles(@NotNull final String text, @NotNull final String report) {
        final String expected = "XINI2505 cycle between computed values: " + report;

        final KeyLoads loads = KeyLoads.script(text.replace('#', '\n') + "\n");
        assertThat(loads.problems()).containsExactly(expected);

        final KeyLoads asked = KeyLoads.script(text.replace('#', '\n') + "\n");
        asked.check(text.contains("z") ? "z" : "a");
        if (text.contains("b")) {
            asked.check("b");
        }
        assertThat(asked.problems()).as("after a question for one key").containsExactly(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("what is evaluated anew with each call, and what a name finds at run time, is no cycle")
    @ValueSource(strings = {
            "a: int = ${ match root.get(\"a\") { Some(_) => 1, _ => 2 } }",
            "[s]\nfn fact(n: long) -> long = if n <= 1 { 1 } else { n * self.fact(n - 1) }\nv = ${ self.fact(5) }",
            "script { fn f(n: int) -> int = if n == 0 { 0 } else { g(n - 1) }; fn g(n: int) -> int = f(n); }"
                    + "\nv = ${ f(3) }",
            "script { struct P { x: int } impl P { fn m(self) -> int = self.m(); } }\nv = ${ P { x: 1 }.m() }"})
    void noCycle(@NotNull final String text) {
        final KeyLoads loads = KeyLoads.script(text + "\n");

        assertThat(loads.problems()).isEmpty();
        assertThat(loads.dependencies().isCyclic(loads.definition("root.xini", text.contains("[s]") ? "s.v"
                : text.startsWith("a") ? "a" : "v"))).isFalse();
    }

    @Test
    @DisplayName("an override reads the value that it replaces by the name of the file")
    void replacedValue() {
        final KeyLoads fine = KeyLoads.files("root.xini",
                "#xini 1\n#include 'base.xini'\n#scripts allow\noverride port = ${ base::port + 1 }\n",
                "base.xini", "#xini 1\n#module base\n#scripts allow\nopen port = ${ 1 }\n");
        final KeyLoads ring = KeyLoads.files("root.xini",
                "#xini 1\n#include 'base.xini'\n#scripts allow\noverride port = ${ base::port + 1 }\n",
                "base.xini", "#xini 1\n#module base\n#scripts allow\nopen port = ${ root.port }\n");

        assertThat(fine.problems()).isEmpty();
        assertThat(fine.verdict("port")).isEqualTo("int");
        assertThat(fine.dependencies().direct(fine.definition("root.xini", "port")))
                .containsExactly(fine.definition("base.xini", "port"));
        assertThat(ring.problems()).singleElement().asString()
                .startsWith("XINI2505 cycle between computed values: `port` -> `port` -> `port`")
                .contains("(root.port)", "(base::port)");
    }

    @Test
    @DisplayName("two separate cycles are two errors, and a value that only leads into one has none")
    void severalCycles() {
        final KeyLoads loads = KeyLoads.script("""
                before: int = ${ self.a }
                a: int = ${ self.b }
                x: int = ${ self.x }
                b: int = ${ self.a }
                after: int = ${ self.n }
                n = 1
                """);
        final KeyDependencies dependencies = loads.dependencies();

        assertThat(loads.problems()).hasSize(2).satisfiesExactly(
                first -> assertThat(first).contains("`a` -> `b` -> `a`"),
                second -> assertThat(second).contains("`x` -> `x`"));
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "a"))).isTrue();
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "b"))).isTrue();
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "x"))).isTrue();
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "before"))).isFalse();
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "n"))).isFalse();
        assertThat(paths(dependencies.transitive(loads.definition("root.xini", "before")))).containsExactly("a", "b");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("constants in a circle are an error, and a constant reads no key")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            const A: int = B; const B: int = A; ~ XINI2505 cycle between computed values: `A` -> `B` -> `A` \
            | `A` needs `B` (B) | `B` needs `A` (A)
            const A: int = root.n;              ~ XINI2317 a constant cannot read a key
            """)
    void constants(@NotNull final String items, @NotNull final String expected) {
        final KeyLoads loads = KeyLoads.script("script { " + items + " }\nn = 1\n");

        assertThat(loads.problems()).singleElement().asString().startsWith(expected);
    }

    @Test
    @DisplayName("a long cycle shows its first steps and counts the rest")
    void longCycle() {
        final KeyLoads loads = KeyLoads.script(chain(39, ": int") + "k39: int = ${ root.k0 }\n"
                + "k40: int = ${ 1 }\n");
        final KeyLoads ring = KeyLoads.script(chain(40, ": int").replace("${ 1 }", "${ root.k0 }"));

        assertThat(loads.problems()).isEmpty();
        assertThat(ring.problems()).singleElement().asString()
                .contains("`k0` -> `k1` -> ", "`k15` -> ... -> `k0`", "`k15` needs `k16`", "and 24 more")
                .doesNotContain("`k16` ->", "`k17`");
    }

    @Test
    @DisplayName("the keys of a script are listed in file order, behind functions and constants, with data")
    void lists() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                script {
                    const K: int = 2;
                    fn item() -> int = root.d + K + root.base;
                }
                d = 1
                a = ${ item() + self.c + self.g() }
                c = ${ self.e }
                e = 5
                fn g() -> int = self.e
                """, "base.xini", "base = 3\nunused = 4\n");
        final KeyDependencies dependencies = loads.dependencies();

        assertThat(loads.problems()).isEmpty();
        assertThat(paths(dependencies.direct(loads.definition("root.xini", "a")))).containsExactly("base", "d", "c",
                "e");
        assertThat(paths(dependencies.direct(loads.definition("root.xini", "g")))).containsExactly("e");
        assertThat(paths(dependencies.transitive(loads.definition("root.xini", "c")))).containsExactly("e");
        assertThat(dependencies.direct(loads.definition("root.xini", "e"))).isEmpty();
        assertThat(dependencies.transitive(loads.definition("root.xini", "gone"))).isEmpty();
        assertThat(dependencies.isCyclic(loads.definition("root.xini", "gone"))).isFalse();
        assertThat(dependencies.direct(loads.definition("base.xini", "unused"))).isEmpty();
    }

    @Test
    @DisplayName("the result compares by its graph and stays the same for other text with the same reads")
    void equality() {
        final String text = "a: int = ${ self.b + 1 }\nb: int = ${ self.n }\nn = 1\n";
        final KeyDependencies first = KeyLoads.script(text).dependencies();

        assertThat(KeyLoads.script(text).dependencies()).isEqualTo(first).hasSameHashCodeAs(first);
        assertThat(KeyLoads.script(text.replace("+ 1", "* 22222")).dependencies()).isEqualTo(first);
        assertThat(KeyLoads.script(text.replace("self.n", "1")).dependencies()).isNotEqualTo(first);
        assertThat(KeyLoads.script(text.replace("self.b + 1", "self.n")).dependencies()).isNotEqualTo(first);
        assertThat(first).isNotEqualTo(null).isNotEqualTo("a").doesNotHaveToString("");
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> KeyDependencies.create(List.of(),
                new BitSet(), new int[1][0], new BitSet()));
    }

    @Test
    @DisplayName("the order of the types stays equal while a script changes without other reads")
    void orderIsStable() {
        final KeyLoads before = KeyLoads.script("a = ${ self.b }\nb = ${ 1 }\n");
        final KeyLoads after = KeyLoads.script("a = ${ 2 + self.b }\nb = ${ \"longer\" }\n");
        final KeyLoads other = KeyLoads.script("a = ${ 2 }\nb = ${ 1 }\n");

        final TypeOrder order = before.load().evaluator().get(KeyQueries.KEY_ORDER, before.load().key());
        assertThat(after.load().evaluator().get(KeyQueries.KEY_ORDER, after.load().key())).isEqualTo(order)
                .hasSameHashCodeAs(order);
        assertThat(other.load().evaluator().get(KeyQueries.KEY_ORDER, other.load().key())).isNotEqualTo(order);
        assertThat(order.depth(before.definition("root.xini", "a"))).isEqualTo(1);
        assertThat(order.depth(before.definition("root.xini", "gone"))).isEqualTo(-1);
    }

    /**
     * Measures the processor time for connecting a chain of values.
     *
     * @param count number of values
     * @param annotation text between a name and its value
     * @return nanoseconds of this thread, the least of three runs
     */
    private static long connected(final int count, @NotNull final String annotation) {
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 3; run++) {
            final KeyLoads loads = KeyLoads.script(chain(count, annotation));
            loads.table();
            final long started = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
            loads.load().evaluator().get(XiniScriptQueries.KEY_DEPENDENCIES, loads.load().key());
            best = Math.min(best, ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - started);
        }
        return best;
    }

    @ParameterizedTest(name = "annotation `{0}`")
    @DisplayName("10,000 values in a row need a small stack and a time that grows with their number")
    @ValueSource(strings = {": int", ""})
    void linear(@NotNull final String annotation) throws InterruptedException {
        onSmallStack(() -> {
            connected(1_250, annotation);

            assertThat((double) connected(10_000, annotation)).isLessThan(24.0 * connected(1_250, annotation));
            final KeyLoads loads = KeyLoads.script(chain(10_000, annotation));
            assertThat(loads.dependencies().transitive(loads.definition("root.xini", "k0"))).hasSize(9_999);
            assertThat(loads.problems()).hasSize(annotation.isEmpty() ? 1 : 0);
        });
    }
}
