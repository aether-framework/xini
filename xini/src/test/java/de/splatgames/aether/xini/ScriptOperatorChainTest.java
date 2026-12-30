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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a long flat chain of operators, which the parser reads by a loop, is checked and evaluated however
 * long it is, also on a thread with a small stack.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ScriptOperatorChainTest {

    /**
     * Number of operands of a chain.
     */
    private static final int TERMS = 10_000;
    /**
     * Number of operands of a very long chain.
     */
    private static final int LONG_TERMS = 50_000;
    /**
     * Stack of the loading thread.
     */
    private static final long STACK = 524_288L;

    /**
     * Lists the chains: the lines of section {@code s} and the value of its key {@code v}.
     *
     * @return the arguments
     */
    @NotNull
    static Stream<org.junit.jupiter.params.provider.Arguments> chains() {
        return Stream.of(
                chain("sum", "v: int = ${ " + join("1", " + ") + " }", "10000"),
                chain("constant", "v: int = ${ C }\nscript { const C: int = " + join("1", " + ") + "; }", "10000"),
                chain("sum of keys", "k: int = 1\nv: int = ${ " + join("self.k", " + ") + " }", "10000"),
                chain("sum of products", "k: int = 1\nv: int = ${ " + join("self.k * 2 - 1", " + ") + " }", "10000"),
                chain("untyped sum", "v = ${ " + join("1", " + ") + " }", "10000"),
                // each step charges the text it builds, so a text chain stays below the allocation limit
                chain("text", "v: string = ${ " + "\"a\" + ".repeat(3_999) + "\"a\" }", "a".repeat(4_000)),
                chain("and", "v: bool = ${ " + join("true", " && ") + " }", "true"),
                chain("or", "v: bool = ${ " + join("false", " || ") + " }", "false"),
                chain("secret", "secret k: int = 1\nsecret v: int = ${ " + join("self.k", " + ") + " }", "10000"),
                chain("function",
                        "v: int = ${ f(1) }\nscript { fn f(a: int) -> int = " + join("a", " + ") + "; }", "10000"),
                chain("check", "v: int = 1\ncheck c = " + join("self.v == 1", " && "), "1"),
                chain("closure", "v: int = ${ let f = |a: int| " + join("a", " + ") + "; f(1) }", "10000"),
                chain("statement", "v: int = ${ let mut x = 0; x += " + join("1", " + ") + "; x }", "10000"));
    }

    /**
     * Makes the arguments of one chain.
     *
     * @param name name of the case
     * @param lines lines of the section
     * @param value value of {@code v}
     * @return the arguments
     */
    @NotNull
    private static org.junit.jupiter.params.provider.Arguments chain(@NotNull final String name,
                                                                     @NotNull final String lines,
                                                                     @NotNull final String value) {
        return org.junit.jupiter.params.provider.Arguments.of(name, lines, value);
    }

    /**
     * Writes a chain.
     *
     * @param term the operand
     * @param operator the operator between two operands
     * @return the chain of {@link #TERMS} operands
     */
    @NotNull
    private static String join(@NotNull final String term, @NotNull final String operator) {
        return (term + operator).repeat(TERMS - 1) + term;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("chains")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void aLongChainLoadsAndEvaluates(@NotNull final String name, @NotNull final String lines,
                                     @NotNull final String value) throws InterruptedException {
        assertLoads(name, lines, value, ScriptPolicy.allow().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("chains")
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void aLongChainEvaluatesOnTheSmallStackOfTheCaller(@NotNull final String name, @NotNull final String lines,
                                                       @NotNull final String value) throws InterruptedException {
        assertLoads(name, lines, value, ScriptPolicy.allow().callerThread().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("veryLongChains")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aVeryLongChainIsCheckedInTimeAndEvaluated(@NotNull final String name, @NotNull final String lines,
                                                   @NotNull final String value) throws InterruptedException {
        assertLoads(name, lines, value, ScriptPolicy.allow().callerThread().build());
    }

    /**
     * Lists chains of {@link #LONG_TERMS} operands, which only a check that costs time in the length of the chain and
     * not in its square loads within the bound.
     *
     * @return the arguments
     */
    @NotNull
    static Stream<org.junit.jupiter.params.provider.Arguments> veryLongChains() {
        return Stream.of(
                chain("sum", "v: int = ${ " + "1 + ".repeat(LONG_TERMS - 1) + "1 }", "50000"),
                chain("and", "v: bool = ${ " + "true && ".repeat(LONG_TERMS - 1) + "true }", "true"),
                chain("sum over lines", "v: int = ${\n" + "1 +\n".repeat(LONG_TERMS - 1) + "1\n}", "50000"));
    }

    /**
     * Loads a file on a thread with a small stack and compares the value of its key {@code v}.
     *
     * @param name name of the case
     * @param lines lines of the section
     * @param value value of {@code v}
     * @param policy what the host grants
     * @throws InterruptedException if the wait is interrupted
     */
    private static void assertLoads(@NotNull final String name, @NotNull final String lines,
                                    @NotNull final String value, @NotNull final ScriptPolicy policy)
            throws InterruptedException {
        final String text = "#xini 1\n#scripts allow\n[s]\n" + lines + "\n";
        final AtomicReference<Object> outcome = new AtomicReference<>("not finished");
        final Thread thread = new Thread(null, () -> {
            try {
                outcome.set(Xini.loader().scripts(policy)
                        .load(XiniSource.text("app.xini", text)).getString("s.v"));
            } catch (final Throwable failure) {
                outcome.set(failure);
            }
        }, "operator-chain", STACK);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);
        assertThat(outcome.get()).as(name).isEqualTo(value);
    }
}
