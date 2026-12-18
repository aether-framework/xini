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

package de.splatgames.aether.xini.benchmarks.format;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures formatting a file that needs changes and one that is already formatted. The file has 1,251 lines for
 * {@code input=typed} and 1,252 lines for {@code input=scripted}.
 * The score is milliseconds per format request, setup excluded.
 *
 * <p>{@code input=typed} uses {@link BenchmarkTexts#typed()}, {@code input=scripted} uses
 * {@link BenchmarkTexts#scripted()}, whose computed values and checks are formatted as script structure. The changed
 * input is the text after {@link BenchmarkTexts#compact(String)}; a changed request parses, formats, reparses and
 * formats again to verify, then computes the edits. The unchanged input is the formatter's own output for the changed
 * input, which is the common case of an editor that formats on save.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFormatter
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class FormatBenchmark {

    /**
     * Creates benchmark state for JMH.
     */
    public FormatBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Formats the input that needs changes.
     *
     * @param state the formatter and the prepared units
     * @return the result, with status {@code FORMATTED}
     */
    @Benchmark
    @NotNull
    public XiniFormatResult formatChanged(@NotNull final Input state) {
        return state.formatter().format(state.unformatted());
    }

    /**
     * Formats the input that is already formatted.
     *
     * @param state the formatter and the prepared units
     * @return the result, with status {@code UNCHANGED}
     */
    @Benchmark
    @NotNull
    public XiniFormatResult formatUnchanged(@NotNull final Input state) {
        return state.formatter().format(state.formatted());
    }

    /**
     * Holds the formatter and the two units of the selected input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #formatChanged(Input)
     */
    @State(Scope.Benchmark)
    public static class Input {

        /**
         * Selected text: {@code typed} or {@code scripted}.
         */
        @Param({"typed", "scripted"})
        @NotNull
        public String input = "typed";

        /**
         * Formatter with the default options.
         */
        @NotNull
        private XiniFormatter formatter = XiniFormatter.create();

        /**
         * Unit that needs formatting; {@code null} before setup and after teardown.
         */
        @Nullable
        private SourceUnit unformatted;

        /**
         * Unit that holds the formatter's own output; {@code null} before setup and after teardown.
         */
        @Nullable
        private SourceUnit formatted;

        /**
         * Creates benchmark state for JMH.
         */
        public Input() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the formatter, compacts the selected text and formats it once to obtain the formatted unit.
         *
         * @throws IllegalArgumentException if {@code input} names no text
         */
        @Setup(Level.Trial)
        public void setUp() {
            final String text = switch (this.input) {
                case "typed" -> BenchmarkTexts.typed();
                case "scripted" -> BenchmarkTexts.scripted();
                default -> throw new IllegalArgumentException("input must be typed or scripted: " + this.input);
            };
            final String name = this.input + ".xini";
            final XiniFormatter created = XiniFormatter.create();
            final SourceUnit compact = SourceUnit.standalone(SourceText.of(name, BenchmarkTexts.compact(text)));
            final String output = created.format(compact).text();
            this.formatter = created;
            this.unformatted = compact;
            this.formatted = SourceUnit.standalone(SourceText.of(name, output));
        }

        /**
         * Drops the units. Safe to call twice and before setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            this.unformatted = null;
            this.formatted = null;
        }

        /**
         * Returns the formatter.
         *
         * @return the formatter
         */
        @NotNull
        XiniFormatter formatter() {
            return this.formatter;
        }

        /**
         * Returns the unit that needs formatting.
         *
         * @return the unit
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        SourceUnit unformatted() {
            final SourceUnit unit = this.unformatted;
            if (unit == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return unit;
        }

        /**
         * Returns the unit that holds formatted text.
         *
         * @return the unit
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        SourceUnit formatted() {
            final SourceUnit unit = this.formatted;
            if (unit == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return unit;
        }
    }
}
