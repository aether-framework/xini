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
package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.show;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.writes;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests random transactions against fresh evaluations: random data keys, computed keys that read them by name and by
 * {@code get}, and mutating functions that write and read in turn and end with a value, a handled {@code Err} of a
 * nested call or a trap. Every read inside a call equals a fresh evaluation against the writes so far, and after every
 * committed call every computed key equals a fresh evaluation of the next state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TransactionPropertyTest {

    /**
     * Number of configurations, one per seed.
     */
    private static final int CONFIGURATIONS = 12;

    /**
     * Calls run against each configuration.
     */
    private static final int CALLS = 6;

    /**
     * Data keys of each configuration.
     */
    private static final int DATA = 4;

    /**
     * Computed keys of each configuration.
     */
    private static final int COMPUTED = 5;

    /**
     * Mutating functions of each configuration.
     */
    private static final int FUNCTIONS = 4;

    /**
     * Base of the number a function builds from the values it reads.
     */
    private static final long BASE = 10_000L;

    /**
     * Processor time all configurations may spend.
     */
    @NotNull
    private static final Duration PROCESSOR_TIME = Duration.ofSeconds(40L);

    /**
     * Processor time of the threads.
     */
    @NotNull
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    @Test
    @Timeout(value = 150, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("every read inside a call and every key after a commit equals a fresh evaluation")
    void transactionsEqualFresh() {
        final long before = THREADS.getCurrentThreadCpuTime();
        final int[] endings = new int[Ending.values().length];
        for (int seed = 0; seed < CONFIGURATIONS; seed++) {
            final Configuration configuration = Configuration.random(new Random(seed));
            final Random calls = new Random(seed * 31L + 7L);
            try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", configuration.text())) {
                assertThat(load.errors()).as("seed %d:%n%s", seed, configuration.text()).isEmpty();
                run(load, configuration, calls, seed, endings);
            }
        }
        final Duration spent = Duration.ofNanos(THREADS.getCurrentThreadCpuTime() - before);

        assertThat(endings).as("every ending ran").doesNotContain(0);
        assertThat(spent).isLessThan(PROCESSOR_TIME);
    }

    /**
     * Runs random reads and calls against one configuration and compares each with fresh evaluations.
     *
     * @param load the load of the configuration, without errors
     * @param configuration the configuration
     * @param calls source of the choices
     * @param seed seed of the configuration, for the messages
     * @param endings counters of the endings that ran, by ordinal
     */
    private static void run(@NotNull final LoadFixture load, @NotNull final Configuration configuration,
                            @NotNull final Random calls, final int seed, @NotNull final int[] endings) {
        try (Transactions states = new Transactions(load)) {
            for (int step = 0; step < CALLS; step++) {
                final String context = "seed " + seed + ", call " + step;
                for (int key = 0; key < COMPUTED; key++) {
                    if (calls.nextBoolean()) {
                        states.read("t.c" + key);
                    }
                }
                final Function function = configuration.functions().get(calls.nextInt(FUNCTIONS));
                endings[function.ending().ordinal()]++;
                final String expected = expect(states, function);
                final ScriptOutcome outcome = states.call("t.f" + function.index());
                if (function.ending() == Ending.TRAP) {
                    assertThat(show(outcome)).as(context).startsWith("XINI3002");
                } else {
                    assertThat(show(outcome)).as(context).isEqualTo(expected);
                }
                for (int key = 0; key < COMPUTED; key++) {
                    assertThat(show(states.read("t.c" + key))).as("%s, key c%d", context, key)
                            .isEqualTo(show(states.fresh("t.c" + key, Map.of())));
                }
            }
        }
    }

    /**
     * Computes what a call of a function returns from fresh evaluations against its writes so far.
     *
     * @param states the current state
     * @param function the function
     * @return the expected value text
     */
    @NotNull
    private static String expect(@NotNull final Transactions states, @NotNull final Function function) {
        final Map<XiniPath, XiniValue> overlay = new HashMap<>();
        long built = 1L;
        for (final Step step : function.steps()) {
            if (step.write()) {
                overlay.put(XiniPath.parse("t.d" + step.key()), XiniValue.of((long) step.value()));
            } else {
                final String read = show(states.fresh("t.c" + step.key(), overlay));
                built = built * BASE + Long.parseLong(read);
            }
        }
        return Long.toString(built);
    }

    /**
     * How a function ends.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Ending {

        /**
         * With the built value.
         */
        VALUE,

        /**
         * With the built value, after a nested call that writes and returns an {@code Err} the caller handles.
         */
        ERR,

        /**
         * With a division by zero.
         */
        TRAP
    }

    /**
     * One step of a function: a write of a data key or a read of a computed key.
     *
     * @param write whether the step writes
     * @param key index of the key
     * @param value written value, unused for a read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Step(boolean write, int key, int value) {
    }

    /**
     * One mutating function.
     *
     * @param index index of the function
     * @param steps its steps
     * @param ending how it ends
     * @param nested key and value the nested call of an {@link Ending#ERR} writes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Function(int index, @NotNull List<Step> steps, @NotNull Ending ending, @NotNull Step nested) {

        /**
         * Writes the function, and for {@link Ending#ERR} its nested function.
         *
         * @param out the text
         */
        void write(@NotNull final StringBuilder out) {
            out.append("mut fn f").append(this.index).append("() -> long {\n    let h0 = 1L;\n");
            int built = 0;
            for (final Step step : this.steps) {
                if (step.write()) {
                    out.append("    self.d").append(step.key()).append(" = ").append(step.value()).append("L;\n");
                } else {
                    out.append("    let h").append(built + 1).append(" = h").append(built).append(" * ").append(BASE)
                            .append("L + self.c").append(step.key()).append(";\n");
                    built++;
                }
            }
            switch (this.ending) {
                case VALUE -> out.append("    h").append(built).append('\n');
                case ERR -> out.append("    h").append(built).append(" + match self.e").append(this.index)
                        .append("() { Ok(v) => v, Err(_) => 0L }\n");
                case TRAP -> out.append("    h").append(built).append(" / (self.d0 - self.d0)\n");
            }
            out.append("}\n");
            if (this.ending == Ending.ERR) {
                out.append("mut fn e").append(this.index).append("() -> Result<long, string> {\n    self.d")
                        .append(this.nested.key()).append(" = ").append(this.nested.value())
                        .append("L;\n    Err(\"no\")\n}\n");
            }
        }
    }

    /**
     * A random configuration.
     *
     * @param text its file text
     * @param functions its mutating functions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Configuration(@NotNull String text, @NotNull List<Function> functions) {

        /**
         * Draws a configuration.
         *
         * @param random source of the choices
         * @return the configuration
         */
        @NotNull
        static Configuration random(@NotNull final Random random) {
            final StringBuilder out = new StringBuilder(LoadFixture.ALLOW).append("\n[t]\n");
            for (int key = 0; key < DATA; key++) {
                out.append("volatile d").append(key).append(": long = ").append(random.nextInt(10)).append('\n');
            }
            for (int key = 0; key < COMPUTED; key++) {
                out.append('c').append(key).append(": long = ${ ");
                final int terms = 1 + random.nextInt(3);
                for (int term = 0; term < terms; term++) {
                    if (term > 0) {
                        out.append(" + ");
                    }
                    final int kind = random.nextInt(key == 0 ? 2 : 3);
                    final int data = random.nextInt(DATA);
                    switch (kind) {
                        case 0 -> out.append("self.d").append(data);
                        case 1 -> out.append("(match self.get(\"d").append(data)
                                .append("\") { Some(Value::Int(v)) => v, _ => 0L })");
                        default -> out.append("self.c").append(random.nextInt(key));
                    }
                }
                out.append(" }\n");
            }
            final List<Function> functions = new ArrayList<>();
            for (int index = 0; index < FUNCTIONS; index++) {
                final List<Step> steps = new ArrayList<>();
                final int count = 1 + random.nextInt(4);
                int reads = 0;
                for (int step = 0; step < count; step++) {
                    final boolean write = reads == 3 || random.nextBoolean();
                    steps.add(write ? new Step(true, random.nextInt(DATA), random.nextInt(10))
                            : new Step(false, random.nextInt(COMPUTED), 0));
                    reads += write ? 0 : 1;
                }
                final Ending ending = Ending.values()[index % Ending.values().length];
                final Function function = new Function(index, List.copyOf(steps), ending,
                        new Step(true, random.nextInt(DATA), random.nextInt(10)));
                function.write(out);
                functions.add(function);
            }
            return new Configuration(out.toString(), List.copyOf(functions));
        }
    }
}
