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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.TypeChecker;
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
 * Verifies the types of assignments to keys and what they count as.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class KeyWriteTest {
    private static final String KEYS = """
            port: u16 = 80
            ratio: double = 0.5
            name: string = "a"
            wait: duration = 1s
            plain = 1
            list: List<int> = [1]
            """;

    /**
     * Checks a {@code mut fn} of the root section.
     *
     * @param statements the statements of the function
     * @return the reports, or the type of the function
     */
    @NotNull
    private static String verdict(@NotNull final String statements) {
        return KeyLoads.script(KEYS + "mut fn v() { " + statements + " }\n").verdict("v");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a literal takes the type of the key")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            self.port = 443;
            self.port += 1;
            self.ratio = 2;
            self.ratio *= 2;
            self.name = "b";
            self.name += "b";
            self.wait = 2s;
            self.wait += 1s;
            self.plain = 2;
            self.list = [];
            self.port = if true { 1 } else { 2 };
            self.port = self.port;
            """)
    void accepted(@NotNull final String statement) {
        assertThat(verdict(statement)).isEqualTo("fn()");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value of another type gives one report at the value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            self.port = "x";              | XINI2606 cannot write `string` to `port` of type `u16`
            self.port = true;             | XINI2606 cannot write `boolean` to `port` of type `u16`
            self.name = 1;                | XINI2606 cannot write `int` to `name` of type `string`
            self.port = self.name;        | XINI2606 cannot write `string` to `port` of type `u16`
            let a: long = 1; self.plain = a; | XINI2606 cannot write `long` to `plain` of type `int`
            self.name = -1;               | XINI2606 cannot write `int` to `name` of type `string`
            self.name = (1.5);            | XINI2606 cannot write `double` to `name` of type `string`
            self.wait = 1;                | XINI2606 cannot write `int` to `wait` of type `duration`
            self.port = 70000;            | XINI2303
            self.port = -1;               | XINI2303
            self.port += "x";             | XINI2307
            self.port = nope;             | XINI2201
            self.port += nope;            | XINI2201
            """)
    void refused(@NotNull final String statement, @NotNull final String expected) {
        assertThat(verdict(statement).lines().toList()).singleElement().asString().startsWith(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the place comes before the target, and the target before the type")
    @CsvSource(delimiter = '~', quoteCharacter = '^', textBlock = """
            fn v() -> int { self.port = 2; 1 }                             ~ XINI2601
            fn v() -> int { self.port = "x"; 1 }                           ~ XINI2601
            fn v() -> int { self.port += "x"; 1 }                          ~ XINI2601
            fn v() -> int { self.calc = 1; 1 }                             ~ XINI2601
            fn v() -> int { self.calc = "x"; 1 }                           ~ XINI2601
            fn v() -> int { self.gone = "x"; 1 }                           ~ XINI2601
            fn v() -> int { self.gone += "x"; 1 }                          ~ XINI2601
            fn v() -> int { self.held = "x"; 1 }                           ~ XINI2601
            mut fn v() { let c = || { self.port = 2; }; }                  ~ XINI2609
            mut fn v() { let c = || { self.calc = "x"; }; }                ~ XINI2609
            mut fn v() { let c = || { self.gone = "x"; }; }                ~ XINI2609
            mut fn v() { self.calc = 1; }                                  ~ XINI2605
            mut fn v() { self.calc = "x"; }                                ~ XINI2605
            mut fn v() { self.gone = 1; }                                  ~ XINI2501
            mut fn v() { self.gone = "x"; }                                ~ XINI2501
            mut fn v() { self.held = 1; }                                  ~ XINI2603
            mut fn v() { self.held = "x"; }                                ~ XINI2603
            mut fn v() { self.port = "x"; }                                ~ XINI2606
            """)
    void order(@NotNull final String line, @NotNull final String code) {
        final KeyLoads loads = KeyLoads.script(KEYS + "calc: int = ${ 1 }\nread-only held: int = 1\n" + line + "\n");

        assertThat(loads.diagnostics("root.xini", "v")).extracting(found -> found.code().id())
                .filteredOn(found -> !found.equals("XINI2801")).containsExactly(code);
    }

    @Test
    @DisplayName("a plain write reads nothing and a compound write reads its key once")
    void reads() {
        final KeyLoads loads = KeyLoads.script(KEYS + """
                mut fn plain_write() { self.port = 1; (self.port) = 2; }
                mut fn compound() { self.port += 1; }
                mut fn both() { self.port = self.port; }
                """);

        final ReadSet plain = loads.check("plain_write").reads();
        assertThat(plain.sites()).isEmpty();
        assertThat(plain.writes()).extracting(site -> loads.text("root.xini", site.span()))
                .containsExactly("self.port", "self.port");
        final ReadSet compound = loads.check("compound").reads();
        assertThat(compound.sites()).hasSize(1);
        assertThat(compound.writes()).hasSize(1);
        assertThat(compound.writes().getFirst().span()).isEqualTo(compound.sites().getFirst().span());
        assertThat(loads.check("both").reads().sites()).hasSize(1);
        assertThat(loads.check("both").reads().writes()).hasSize(1);
        assertThat(loads.dependencies().direct(loads.definition("root.xini", "plain_write"))).isEmpty();
        assertThat(loads.dependencies().direct(loads.definition("root.xini", "compound")))
                .containsExactly(loads.definition("root.xini", "port"));
    }

    @Test
    @DisplayName("a write depends on no value: a new value of the same type gives the same answer")
    void values() {
        final String text = "port: u16 = %s\nmut fn v() { self.port += 1; self.port = 3; }\n";
        final KeyLoads before = KeyLoads.script(text.formatted("80"));
        final KeyLoads after = KeyLoads.script(text.formatted("65535"));

        assertThat(after.check("v").facts()).isEqualTo(before.check("v").facts());
        assertThat(after.load().evaluator().get(KeyQueries.WRITE_FACTS, after.definition("root.xini", "port")))
                .isEqualTo(before.load().evaluator().get(KeyQueries.WRITE_FACTS,
                        before.definition("root.xini", "port")));
        assertThat(after.load().evaluator().get(XiniScriptQueries.KEY_FACTS, after.definition("root.xini", "port")))
                .isEqualTo(before.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                        before.definition("root.xini", "port")));
    }

    @Test
    @DisplayName("a writer of a secret key shows none of its literals, and a compound write reads the secret")
    void secrets() {
        final KeyLoads loads = KeyLoads.script("""
                secret token: string = "qwertyuiop"
                secret pin: u16 = 4711
                calc: int = ${ 1 }
                secret mut fn a() { self.pin = "asdfghjkl"; self.calc = "asdfghjkl"; self.get("asdfghjkl") = 1; }
                mut fn b() { self.token += "x"; }
                mut fn c() { self.token = "x"; }
                """);

        final List<Diagnostic> found = loads.diagnostics("root.xini", "a");
        assertThat(found).extracting(one -> one.code().id())
                .containsExactlyInAnyOrder("XINI2606", "XINI2605", "XINI2605");
        assertThat(loads.verdict("a")).doesNotContain("asdf", "qwer", "4711");
        assertThat(found).allSatisfy(one -> assertThat(one.toString()).doesNotContain("asdf", "qwer", "4711"));
        assertThat(loads.check("b").secretReads()).hasSize(1);
        assertThat(loads.check("c").secretReads()).isEmpty();
    }

    @Test
    @DisplayName("a body with many wrong writes ends at the limit of reports")
    void manyReports() {
        assertThat(KeyLoads.script(KEYS + "mut fn v() { " + "self.port = \"x\"; ".repeat(5_000) + "}\n")
                .diagnostics("root.xini", "v")).hasSizeBetween(4_000, TypeChecker.MAX_DIAGNOSTICS);
    }

    @Test
    @DisplayName("writes in a deep nest of blocks end with a report, also on a small stack")
    void deepNesting() throws InterruptedException {
        final AtomicReference<CheckedScript> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            final KeyLoads loads = KeyLoads.script(KEYS + "mut fn v() { " + "if true { self.port += 1; ".repeat(120)
                    + "}".repeat(120) + " }\n");
            result.set(loads.check("v"));
        }, "deep-writes", 1L << 20);
        thread.setUncaughtExceptionHandler((ignored, thrown) -> failure.set(thrown));
        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("still checking after 40 s").isFalse();
        assertThat(failure.get()).isNull();
        assertThat(Objects.requireNonNull(result.get()).type()).hasToString("fn()");
    }

    @Test
    @DisplayName("a written path of 5,000 segments is followed, and a cancelled load ends in the middle of it")
    void longPath() {
        final KeyLoads loads = KeyLoads.script("[a]\nk: int = 1\n[t]\nmut fn v() { root" + ".a".repeat(5_000)
                + " = 1; }\n");

        assertThat(loads.diagnostics("root.xini", "t.v")).singleElement()
                .satisfies(found -> assertThat(found.code().id()).isEqualTo("XINI2501"));
        final KeyScript script = loads.keyScript("root.xini", "t.v");
        assertThatThrownBy(() -> new ReadCollector(loads.load().key().root(), XiniPath.parse("t"), false, false,
                loads.table(), loads.scopes(), Diagnostics.create(),
                Budget.builder().cancellation(() -> true).build(), 0, true)
                .collect(Objects.requireNonNull(script.node(), "node"), true)).isInstanceOf(CancelledException.class);
    }
}
