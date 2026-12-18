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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Generated configurations give the same values, refusals, failure codes and change events in a worker as in process,
 * after every one of a series of live changes.
 *
 * <p>The seeds are fixed, so every run checks the same configurations. Each {@link Shape} has its own seeds. A failure
 * names the seed, the files and the steps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class TierAgreementTest {

    /**
     * Seeds of each shape.
     */
    private static final int SEEDS = 4;

    /**
     * Steps of each configuration.
     */
    private static final int STEPS = 14;

    /**
     * Shapes that run at the same time, each with a worker.
     */
    private static final int WORKERS = 4;

    /**
     * Value the checks compare against.
     */
    private static final int LIMIT = 200;

    /**
     * Computed keys of other types than a number.
     */
    private static final List<String> TYPED = List.of("tag", "scaled", "off", "longer", "more");

    /**
     * What the configurations of a group of seeds are made of.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * Every computed key reads the one before.
         */
        CHAIN,

        /**
         * Computed keys read data keys, and one reads them all.
         */
        FAN,

        /**
         * Layers of computed keys that share the keys of the layer before.
         */
        LAYERS,

        /**
         * Chains in an included file whose links are {@code local} in part, read by the includer.
         */
        LOCAL,

        /**
         * Keys of an included file, data and computed, that the includer overrides.
         */
        SHADOWED,

        /**
         * Chains of secret keys.
         */
        SECRET,

        /**
         * Keys and a check that list the keys and sections of a section, or ask whether one exists.
         */
        LISTING,

        /**
         * Keys read by a computed name, which may be absent.
         */
        DYNAMIC
    }

    /**
     * Threads that compare the shapes.
     */
    @NotNull
    private static final ExecutorService THREADS = Executors.newFixedThreadPool(WORKERS);

    /**
     * Isolated tiers, without and with the evaluation of every key after the first request.
     */
    @NotNull
    private static final Map<Boolean, XiniIsolation> ISOLATIONS = new LinkedHashMap<>();

    /**
     * Comparisons that were started, by the name of their case.
     */
    @NotNull
    private static final Map<String, Future<?>> COMPARISONS = new LinkedHashMap<>();

    /**
     * Starts the comparison of every shape, so that the shapes run side by side.
     */
    @BeforeAll
    static void start() {
        for (final boolean all : new boolean[] {false, true}) {
            final XiniIsolation isolation = XiniIsolation.builder()
                    .settings(IsolationSettings.defaults().withWorkers(WORKERS)).evaluateAllAfterLoad(all).build();
            ISOLATIONS.put(all, isolation);
            for (final Shape shape : Shape.values()) {
                COMPARISONS.put(all + " " + shape, THREADS.submit(() -> agrees(isolation, shape)));
            }
        }
    }

    /**
     * Ends the comparisons and the workers.
     */
    @AfterAll
    static void end() {
        THREADS.shutdownNow();
        ISOLATIONS.values().forEach(XiniIsolation::close);
    }

    /**
     * Lists every shape in both modes of the isolated tier.
     *
     * @return the mode and the shape of each case
     */
    @NotNull
    static Stream<Arguments> shapes() {
        return Stream.of(false, true).flatMap(all ->
                Stream.of(Shape.values()).map(shape -> Arguments.of(all, shape)));
    }

    /**
     * Every seed of one shape agrees.
     *
     * @param all whether the worker evaluates every key after the first request
     * @param shape the shape
     * @throws Exception if the shape disagrees or does not end in time
     */
    @ParameterizedTest
    @MethodSource("shapes")
    void generatedConfigurationsAgree(final boolean all, @NotNull final Shape shape) throws Exception {
        Objects.requireNonNull(COMPARISONS.get(all + " " + shape), "comparison").get(60L, TimeUnit.SECONDS);
    }

    /**
     * Compares both tiers on every seed of a shape.
     *
     * @param isolation the isolated tier
     * @param shape the shape
     */
    private static void agrees(@NotNull final XiniIsolation isolation, @NotNull final Shape shape) {
        final StringBuilder seen = new StringBuilder();
        for (int seed = 0; seed < SEEDS; seed++) {
            final Case generated = new Case(shape, seed);
            final List<String> inProcess = TierTranscript.of(ScriptExecutorFactory.inProcess(),
                    generated.files(), generated.steps());
            assertThat(TierTranscript.of(isolation, generated.files(), generated.steps()))
                    .as("%s seed %d\n%s", shape, seed, generated.files()).isEqualTo(inProcess);
            seen.append(String.join("\n", inProcess)).append('\n');
        }
        assertThat(seen).as("the seeds of %s accept and refuse changes", shape)
                .contains("-> ok {").contains("-> refused [");
    }

    /**
     * One generated configuration and its steps.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Case {

        /**
         * Source of every choice.
         */
        @NotNull
        private final Random random;

        /**
         * Lines of the section {@code s} in the root file.
         */
        @NotNull
        private final StringBuilder root = new StringBuilder();

        /**
         * Lines of the section {@code s} in the included file.
         */
        @NotNull
        private final StringBuilder base = new StringBuilder();

        /**
         * Keys that can be read as a number.
         */
        @NotNull
        private final List<String> readable = new ArrayList<>();

        /**
         * Keys a step sets or removes.
         */
        @NotNull
        private final List<String> editable = new ArrayList<>();

        /**
         * Steps to run.
         */
        @NotNull
        private final List<String> steps = new ArrayList<>();

        /**
         * Generates the configuration of a seed.
         *
         * @param shape what it is made of
         * @param seed number of the seed within its shape
         */
        Case(@NotNull final Shape shape, final int seed) {
            this.random = new Random(1_000L * shape.ordinal() + seed);
            final String kind = switch (shape) {
                case SECRET -> "secret ";
                case SHADOWED -> "open ";
                default -> "";
            };
            final boolean included = switch (shape) {
                case LOCAL, SHADOWED, LISTING -> true;
                default -> this.random.nextBoolean();
            };
            final StringBuilder first = included ? this.base : this.root;
            for (int index = 0; index < 3; index++) {
                data(first, kind, "x" + index, 1 + this.random.nextInt(9));
                this.editable.add("s.x" + index);
            }
            final String last = switch (shape) {
                case CHAIN, SECRET -> this.chain(first, kind, 4 + this.random.nextInt(5), false);
                case LOCAL -> this.chain(this.base, kind, 4 + this.random.nextInt(4), true);
                case FAN -> this.fan(first);
                case LAYERS -> this.layers(first);
                case SHADOWED -> this.shadowed();
                case LISTING -> this.listing(first);
                case DYNAMIC -> this.dynamic(first);
            };
            this.root.append(kind).append("top: int = ${ self.").append(last).append(" + 1 }\n");
            this.readable.add("s.top");
            this.root.append("check ok = self.top < ").append(LIMIT).append("\n");
            if (this.random.nextBoolean()) {
                first.append("check inner = self.x0 + self.x1 < ").append(LIMIT).append("\n");
            }
            this.others();
            if (shape == Shape.LISTING) {
                // a key set live is listed last and, once saved, behind the keys of the root file
                this.root.append("check place = self.keys()[").append(this.root.toString().lines()
                        .filter(line -> !line.startsWith("check ")).count()).append("] != \"new1\"\n");
            }
            this.steps(shape);
            this.ending(shape == Shape.LISTING && seed % 2 == 0);
        }

        /**
         * Returns the files.
         *
         * @return the texts by name
         */
        @NotNull
        Map<String, String> files() {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put(TierTranscript.ROOT, TierTranscript.HEAD
                    + (this.base.isEmpty() ? "" : "#include 'base.xini'\n") + "[s]\n" + this.root);
            if (!this.base.isEmpty()) {
                files.put("base.xini", TierTranscript.HEAD + "[s]\n" + this.base);
            }
            return files;
        }

        /**
         * Returns the steps.
         *
         * @return the steps in order
         */
        @NotNull
        List<String> steps() {
            return this.steps;
        }

        /**
         * Adds keys of other types than a number, computed ones over them, and a key no script reads.
         */
        private void others() {
            this.root.append("label: string = \"a\"\ntag: string = ${ \"<\\{self.label}>\" }\n")
                    .append("rate: decimal = 1.50\n")
                    .append("scaled: decimal = ${ if self.label == \"a\" { self.rate } else { 2.25 } }\n")
                    .append("flag: bool = true\noff: bool = ${ !self.flag }\n")
                    .append("wait: duration = 90s\nlonger: duration = ${ self.wait + self.wait }\n")
                    .append("more: List<string> = ${ [self.label, self.tag] }\n")
                    .append("spare: int = 1\n");
        }

        /**
         * Adds the last steps, after which a check may refuse every change: a save that changes the order in which a
         * section lists its keys, or a reload of a file whose new limit refuses one of the kept changes.
         *
         * @param reorders whether the save comes, not the reload
         */
        private void ending(final boolean reorders) {
            this.steps.add("limit " + 10 * LIMIT);
            this.steps.add("discard");
            this.steps.add("reload");
            if (reorders) {
                this.steps.addAll(List.of("remove s.new1", "save", "set s.new1 3", "list s.order", "save",
                        "list s.order", "set s.spare 2"));
            } else {
                final String key = "s.x" + this.random.nextInt(3);
                this.steps.addAll(List.of("set s.spare 2", "set " + key + " " + (20 + this.random.nextInt(9)),
                        "sets s.label z", "get s.top", "limit s.top", "reload", "value " + key, "value s.spare",
                        "value s.tag", "set " + key + " 90", "set " + key + " 0"));
            }
            this.steps.add("get s.top");
        }

        /**
         * Adds a data key.
         *
         * @param file the lines to add to
         * @param kind the modifiers of the key
         * @param name the key
         * @param value its value
         */
        private static void data(@NotNull final StringBuilder file, @NotNull final String kind,
                                 @NotNull final String name, final int value) {
            file.append(kind).append(name).append(": int = ").append(value).append('\n');
        }

        /**
         * Adds a computed key that can be read and edited.
         *
         * @param file the lines to add to
         * @param kind the modifiers of the key
         * @param name the key
         * @param expression its script
         * @return the key
         */
        @NotNull
        private String computed(@NotNull final StringBuilder file, @NotNull final String kind,
                                @NotNull final String name, @NotNull final String expression) {
            file.append(kind).append(name).append(": int = ${ ").append(expression).append(" }\n");
            this.readable.add("s." + name);
            return name;
        }

        /**
         * Adds a chain over the data keys.
         *
         * @param file the lines to add to
         * @param kind the modifiers of the keys
         * @param length the number of links
         * @param hidden whether some links are {@code local}
         * @return the last link
         */
        @NotNull
        private String chain(@NotNull final StringBuilder file, @NotNull final String kind, final int length,
                             final boolean hidden) {
            String before = "x0";
            for (int index = 0; index < length; index++) {
                final String expression = "self." + before + " + self.x" + this.random.nextInt(3);
                before = "k" + index;
                if (hidden && index + 1 < length && (index == 0 || this.random.nextBoolean())) {
                    file.append("local ").append(before).append(": int = ${ ").append(expression).append(" }\n");
                } else {
                    this.computed(file, kind, before, expression);
                }
            }
            return before;
        }

        /**
         * Adds keys over the data keys and one that reads them all.
         *
         * @param file the lines to add to
         * @return the key that reads all
         */
        @NotNull
        private String fan(@NotNull final StringBuilder file) {
            final StringBuilder sum = new StringBuilder("0");
            for (int index = 0; index < 6; index++) {
                sum.append(" + self.").append(this.computed(file, "", "k" + index,
                        "self.x" + this.random.nextInt(3) + " * " + (1 + this.random.nextInt(3))));
            }
            return this.computed(file, "", "all", sum.toString());
        }

        /**
         * Adds layers of keys, each the mean of two keys of the layer before.
         *
         * @param file the lines to add to
         * @return a key of the last layer
         */
        @NotNull
        private String layers(@NotNull final StringBuilder file) {
            final int width = 3;
            final int depth = 8 + this.random.nextInt(8);
            for (int layer = 0; layer < depth; layer++) {
                for (int index = 0; index < width; index++) {
                    final String before = layer == 0 ? "x" : "k" + (layer - 1) + "_";
                    this.computed(file, "", "k" + layer + "_" + index, "(self." + before + index + " + self."
                            + before + this.random.nextInt(width) + ") / 2 + 1");
                }
            }
            return "k" + (depth - 1) + "_0";
        }

        /**
         * Adds a chain to the included file and overrides a data key and a link of it in the root.
         *
         * @return the last link
         */
        @NotNull
        private String shadowed() {
            final int length = 4 + this.random.nextInt(3);
            final String last = this.chain(this.base, "open ", length, false);
            this.root.append("override x1: int = ").append(10 + this.random.nextInt(9)).append('\n');
            this.root.append("override k").append(this.random.nextInt(length - 1)).append(": int = ${ self.x2 + ")
                    .append(this.random.nextInt(9)).append(" }\n");
            return last;
        }

        /**
         * Adds keys that list a section and ask for keys in it.
         *
         * @param file the lines to add to
         * @return a key that counts both
         */
        @NotNull
        private String listing(@NotNull final StringBuilder file) {
            file.append("order = ${ self.keys() }\nparts = ${ self.sections() }\n");
            this.computed(file, "", "has", "if root.has(\"s.new1\") { 1 } else { 0 }");
            this.computed(file, "", "part", "if root.has(\"s.part\") { 1 } else { 0 }");
            this.computed(file, "", "count", "self.keys().len() + self.sections().len() + self.x0");
            return this.computed(file, "", "mixed", "self.count + self.has");
        }

        /**
         * Adds keys that read others by name.
         *
         * @param file the lines to add to
         * @return the last one
         */
        @NotNull
        private String dynamic(@NotNull final StringBuilder file) {
            final String[] names = {"x0", "x1", "x2", "new0", "new1", "part.new0"};
            for (int index = 0; index < 4; index++) {
                final String expression = "match root.get(\"s." + names[this.random.nextInt(names.length)]
                        + "\") { Some(Value::Int(v)) => v, _ => -1L }";
                file.append("d").append(index).append(": long = ${ ").append(expression).append(" }\n");
                this.readable.add("s.d" + index);
            }
            return this.computed(file, "", "both", "self.x0 + self.x1");
        }

        /**
         * Chooses the steps: reads between changes, so that some keys are known and others are not when a change
         * comes.
         *
         * @param shape the shape of the configuration
         */
        private void steps(@NotNull final Shape shape) {
            this.editable.add(this.readable.get(this.random.nextInt(this.readable.size())));
            this.editable.add("s.new0");
            this.editable.add("s.new1");
            this.editable.add("s.part.new0");
            this.reads(shape);
            for (int index = 0; index < STEPS; index++) {
                final String key = this.editable.get(this.random.nextInt(this.editable.size()));
                final int value = this.random.nextInt(4) == 0 ? LIMIT + this.random.nextInt(100)
                        : this.random.nextInt(12);
                this.steps.add(switch (this.random.nextInt(12)) {
                    case 0, 1 -> "remove " + key;
                    case 2 -> "reset " + key;
                    case 3, 4 -> "edit " + key + "=" + value + " s.x" + this.random.nextInt(3) + "="
                            + this.random.nextInt(9) + " -s.new0";
                    case 5 -> this.random.nextInt(3) == 0 ? "discard" : "sets s.label v" + value;
                    case 6 -> this.random.nextBoolean() ? "save" : "reload";
                    default -> "set " + key + " " + value;
                });
                this.reads(shape);
            }
        }

        /**
         * Adds reads of some keys in a random order.
         *
         * @param shape the shape of the configuration
         */
        private void reads(@NotNull final Shape shape) {
            for (int index = this.random.nextInt(4); index > 0; index--) {
                this.steps.add("get " + this.readable.get(this.random.nextInt(this.readable.size())));
            }
            if (this.random.nextInt(3) == 0) {
                this.steps.add("value s." + TYPED.get(this.random.nextInt(TYPED.size())));
            }
            if (shape == Shape.LISTING) {
                this.steps.add(this.random.nextBoolean() ? "list s.order" : "list s.parts");
            }
        }
    }
}
