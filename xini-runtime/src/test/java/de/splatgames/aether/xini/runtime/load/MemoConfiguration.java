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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Generates a configuration of data keys and computed keys in the section {@code m}, and changes of its data keys.
 *
 * <p>Data keys are {@code d0}, {@code d1}, ..., secret data keys {@code s0}, {@code s1}, ..., and computed keys
 * {@code c0}, {@code c1}, ... Each computed key adds one to three terms. A static read of a computed key names only
 * an earlier one, so the load never has a static cycle, and a key that names a secret key statically is secret
 * itself, so the load has no error. Without traps, a dynamic read through {@code root.get} names a data key, an
 * earlier computed key or an absent key, and never a secret key from a non-secret one. With traps, terms may divide
 * by a data key that can be zero, recurse as deep as a data key says, read any computed key dynamically (a cycle
 * when the read comes back), read the clock (volatile), and read a secret key dynamically from a non-secret key.
 *
 * <p>Every term that can trap or make a key volatile records its {@link Feature}, so an oracle accepts the code of a
 * trap only where the configuration contains what raises it. With traps, the first choice is a focus: a key that
 * certainly reaches the focused feature on its first read is added, which lets a committed fuzzer input of one byte
 * select what it reaches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoConfiguration {

    /**
     * Prefix of every secret value, ten digits in all, which no other value of a configuration reaches.
     */
    static final long SECRET_BASE = 7_300_000_000L;

    /**
     * Greatest number of data keys.
     */
    private static final int MAX_DATA = 5;

    /**
     * Greatest number of computed keys.
     */
    private static final int MAX_COMPUTED = 8;

    /**
     * Depth of the recursion of a key that certainly exceeds the limits of the oracle.
     */
    private static final int DEEP = 100_000;

    /**
     * Whether terms that trap or are volatile are generated.
     */
    private final boolean traps;

    /**
     * Values of the data keys by index.
     */
    @NotNull
    private final long[] data;

    /**
     * Values of the secret data keys by index.
     */
    @NotNull
    private final long[] secrets;

    /**
     * Computed keys in order.
     */
    @NotNull
    private final List<Computed> computed = new ArrayList<>();

    /**
     * What the configuration contains that can trap or make a key volatile.
     */
    @NotNull
    private final Set<Feature> features = EnumSet.noneOf(Feature.class);

    /**
     * Every secret value the configuration had, so that no later view shows an earlier one.
     */
    @NotNull
    private final Set<Long> secretValues = new LinkedHashSet<>();

    /**
     * Whether each computed key is secret, chosen before any body so that a dynamic read knows what it reaches.
     */
    @NotNull
    private final boolean[] secrecy;

    /**
     * Feature that the first read certainly reaches, or {@code null}.
     */
    @Nullable
    private final Feature focus;

    /**
     * Whether the optional data key {@code e} exists; only a configuration with traps has it, and a change removes or
     * adds it, which makes a reader trap with {@code XINI3007} and changes the members of the section.
     */
    private boolean optional = true;

    /**
     * Generates a configuration.
     *
     * @param choices source of the decisions
     * @param traps whether terms that trap or are volatile are generated
     */
    private MemoConfiguration(@NotNull final Choices choices, final boolean traps) {
        this.traps = traps;
        final int focusIndex = traps ? choices.consumeInt(0, Feature.values().length) : 0;
        this.focus = focusIndex == 0 ? null : Feature.values()[focusIndex - 1];
        this.data = new long[choices.consumeInt(1, MAX_DATA)];
        this.secrets = new long[choices.consumeInt(this.focus == Feature.SECRET_READ ? 1 : 0, 2)];
        for (int index = 0; index < this.data.length; index++) {
            this.data[index] = this.dataValue(choices);
        }
        for (int index = 0; index < this.secrets.length; index++) {
            this.secrets[index] = this.secretValue(choices);
        }
        final int count = choices.consumeInt(1, MAX_COMPUTED);
        this.secrecy = new boolean[count];
        for (int index = 0; index < count; index++) {
            this.secrecy[index] = choices.consumeInt(0, 3) == 0;
        }
        for (int index = 0; index < count; index++) {
            final boolean secret = this.secrecy[index];
            final int terms = choices.consumeInt(1, 3);
            final List<String> parts = new ArrayList<>(terms);
            for (int term = 0; term < terms; term++) {
                parts.add(this.term(choices, index, count, secret));
            }
            this.computed.add(new Computed("c" + index, secret, String.join(" + ", parts)));
        }
        if (this.focus != null) {
            this.computed.add(0, this.focused(this.focus));
        }
    }

    /**
     * Generates a configuration without traps and volatile keys.
     *
     * @param choices source of the decisions
     * @return the configuration
     */
    @NotNull
    static MemoConfiguration plain(@NotNull final Choices choices) {
        return new MemoConfiguration(choices, false);
    }

    /**
     * Generates a configuration that may trap and may have volatile keys.
     *
     * @param choices source of the decisions
     * @return the configuration
     */
    @NotNull
    static MemoConfiguration trapping(@NotNull final Choices choices) {
        return new MemoConfiguration(choices, true);
    }

    /**
     * Returns the text of the file.
     *
     * @return the configuration file
     */
    @NotNull
    String text() {
        final StringBuilder text = new StringBuilder(LoadFixture.ALLOW).append("\nscript {\n");
        if (this.features.contains(Feature.VOLATILE)) {
            text.append(" extern clock;\n");
        }
        text.append(" fn spin(n: long) -> long { if n <= 0L { 0L } else { spin(n - 1L) + 1L } }\n}\n[m]\n");
        for (int index = 0; index < this.data.length; index++) {
            text.append('d').append(index).append(": long = ").append(this.data[index]).append('\n');
        }
        for (int index = 0; index < this.secrets.length; index++) {
            text.append("secret s").append(index).append(": long = ").append(this.secrets[index]).append('\n');
        }
        if (this.traps && this.optional) {
            text.append("e: long = 5\n");
        }
        for (final Computed key : this.computed) {
            text.append(key.secret() ? "secret " : "").append(key.name()).append(": long = ${ ").append(key.body())
                    .append(" }\n");
        }
        if (this.traps) {
            text.append("x0: long = ${ match root.get(\"m.e\").unwrap() { Value::Int(v) => v, _ => 0L } }\n");
            text.append("x1: int = ${ self.keys().len() }\n");
        }
        return text.toString();
    }

    /**
     * Returns the paths of the computed keys in file order.
     *
     * @return dotted paths
     */
    @NotNull
    List<String> computedPaths() {
        final List<String> paths = new ArrayList<>(this.computed.stream().map(key -> "m." + key.name()).toList());
        if (this.traps) {
            paths.add("m.x0");
            paths.add("m.x1");
        }
        return List.copyOf(paths);
    }

    /**
     * Returns what the configuration contains that can trap or make a key volatile.
     *
     * @return the features, a copy
     */
    @NotNull
    Set<Feature> features() {
        return EnumSet.copyOf(this.features);
    }

    /**
     * Returns the feature that the first reads certainly reach.
     *
     * @return the focus, or {@code null}
     */
    @Nullable
    Feature focus() {
        return this.focus;
    }

    /**
     * Returns the canonical texts of every secret value the configuration had.
     *
     * @return texts of the values
     */
    @NotNull
    List<String> secretTexts() {
        return this.secretValues.stream().map(String::valueOf).toList();
    }

    /**
     * Sets one to three data keys or secret data keys to new values.
     *
     * @param choices source of the decisions
     * @return the paths of the changed keys and of the sections whose members changed
     */
    @NotNull
    List<String> set(@NotNull final Choices choices) {
        final int changes = choices.consumeInt(1, 3);
        final Set<String> changed = new LinkedHashSet<>();
        for (int change = 0; change < changes; change++) {
            final int index = choices.consumeInt(0, this.data.length + this.secrets.length - 1);
            if (index < this.data.length) {
                this.data[index] = this.dataValue(choices);
                changed.add("m.d" + index);
            } else {
                this.secrets[index - this.data.length] = this.secretValue(choices);
                changed.add("m.s" + (index - this.data.length));
            }
        }
        if (this.traps && choices.consumeInt(0, 2) == 0) {
            this.optional = !this.optional;
            changed.add("m.e");
            changed.add("m");
        }
        return List.copyOf(changed);
    }

    /**
     * Chooses the changes of a read that runs under an overlay of one data key.
     *
     * @param choices source of the decisions
     * @return path of a data key and the value the overlay gives it
     */
    @NotNull
    Overlay overlay(@NotNull final Choices choices) {
        return new Overlay("m.d" + choices.consumeInt(0, this.data.length - 1), choices.consumeInt(0, 60));
    }

    /**
     * Reports whether the optional data key exists.
     *
     * @return {@code true} if it does
     */
    boolean hasOptional() {
        return this.optional;
    }

    /**
     * An overlay of one data key.
     *
     * @param path dotted path of the key
     * @param value its value in the overlay
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Overlay(@NotNull String path, long value) {
    }

    /**
     * Chooses the value of a data key: zero is possible only with traps, where it divides.
     *
     * @param choices source of the decisions
     * @return the value
     */
    private long dataValue(@NotNull final Choices choices) {
        return this.traps ? choices.consumeInt(0, 60) : choices.consumeInt(1, 99);
    }

    /**
     * Chooses the value of a secret data key and remembers it.
     *
     * @param choices source of the decisions
     * @return a value of ten digits that starts with {@code 73}
     */
    private long secretValue(@NotNull final Choices choices) {
        final long value = SECRET_BASE + choices.consumeInt(0, 999_999) * 1_000L + 7L;
        this.secretValues.add(value);
        return value;
    }

    /**
     * Generates one term of a computed key.
     *
     * @param choices source of the decisions
     * @param index index of the computed key
     * @param count number of generated computed keys
     * @param secret whether the computed key is secret
     * @return the term
     */
    @NotNull
    private String term(@NotNull final Choices choices, final int index, final int count, final boolean secret) {
        final int kinds = this.traps ? 12 : 7;
        return switch (choices.consumeInt(0, kinds - 1)) {
            case 0 -> choices.consumeInt(0, 9) + "L";
            case 1 -> "self.d" + choices.consumeInt(0, this.data.length - 1);
            case 2 -> dynamic("m.d" + choices.consumeInt(0, this.data.length - 1));
            case 3 -> this.earlier(choices, index, secret, false);
            case 4 -> this.earlier(choices, index, secret, true);
            case 5 -> secret && this.secrets.length > 0
                    ? "self.s" + choices.consumeInt(0, this.secrets.length - 1) : "1L";
            case 6 -> dynamic("m.nope" + choices.consumeInt(0, 1));
            case 7 -> {
                this.features.add(Feature.DIVISION);
                yield "(100L / self.d" + choices.consumeInt(0, this.data.length - 1) + ")";
            }
            case 8 -> {
                this.features.add(Feature.LIMIT);
                yield "spin(self.d" + choices.consumeInt(0, this.data.length - 1) + ")";
            }
            case 9 -> {
                this.features.add(Feature.CYCLE);
                final int target = choices.consumeInt(0, count - 1);
                if (this.secrecy[target] && !secret) {
                    this.features.add(Feature.SECRET_READ);
                }
                yield dynamic("m.c" + target);
            }
            case 10 -> {
                this.features.add(Feature.VOLATILE);
                yield "(clock::unix_millis() % 7L)";
            }
            default -> {
                if (this.secrets.length == 0) {
                    yield "2L";
                }
                if (!secret) {
                    this.features.add(Feature.SECRET_READ);
                }
                yield dynamic("m.s" + choices.consumeInt(0, this.secrets.length - 1));
            }
        };
    }

    /**
     * Reads an earlier computed key, statically or dynamically, that a key of the given secrecy may read.
     *
     * @param choices source of the decisions
     * @param index index of the reading key
     * @param secret whether the reading key is secret
     * @param dynamically whether the read goes through {@code root.get}
     * @return the term, or a literal when no earlier key qualifies
     */
    @NotNull
    private String earlier(@NotNull final Choices choices, final int index, final boolean secret,
                           final boolean dynamically) {
        if (index == 0) {
            return "3L";
        }
        final Computed target = this.computed.get(choices.consumeInt(0, index - 1));
        if (target.secret() && !secret) {
            return "4L";
        }
        return dynamically ? dynamic("m." + target.name()) : "self." + target.name();
    }

    /**
     * Returns the key that certainly reaches a feature on its first read.
     *
     * @param feature the focus
     * @return a computed key named {@code focus}
     */
    @NotNull
    private Computed focused(@NotNull final Feature feature) {
        this.features.add(feature);
        return switch (feature) {
            case DIVISION -> new Computed("focus", false, "100L / (self.d0 - self.d0)");
            case LIMIT -> new Computed("focus", false, "spin(" + DEEP + "L)");
            case CYCLE -> new Computed("focus", false, dynamic("m.focus"));
            case VOLATILE -> new Computed("focus", false, "clock::unix_millis() % 7L");
            case SECRET_READ -> new Computed("focus", false, dynamic("m.s0"));
        };
    }

    /**
     * Reads a key through {@code root.get}, as zero when it is absent or no integer.
     *
     * @param path dotted path of the key
     * @return the term
     */
    @NotNull
    private static String dynamic(@NotNull final String path) {
        return "(match root.get(\"" + path + "\") { Some(Value::Int(v)) => v, _ => 0L })";
    }

    /**
     * What a configuration contains that can trap or make a key volatile.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Feature {

        /**
         * A division by a data key, {@code XINI3002} when it is zero.
         */
        DIVISION,

        /**
         * A recursion as deep as a data key, {@code XINI3011} or {@code XINI3012} beyond the limits.
         */
        LIMIT,

        /**
         * A dynamic read of any computed key, {@code XINI3010} when it comes back.
         */
        CYCLE,

        /**
         * A read of the clock, which makes the key and its readers volatile.
         */
        VOLATILE,

        /**
         * A dynamic read of a secret key from a non-secret key, {@code XINI3020}.
         */
        SECRET_READ
    }

    /**
     * One computed key.
     *
     * @param name name in the section {@code m}
     * @param secret whether the key is declared secret
     * @param body expression of the script
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Computed(@NotNull String name, boolean secret, @NotNull String body) {
    }

    /**
     * Source of the decisions of the generator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Choices {

        /**
         * Chooses a number.
         *
         * @param low least number, inclusive
         * @param high greatest number, inclusive
         * @return the number
         */
        int consumeInt(final int low, final int high);
    }

    /**
     * Decisions from a seeded random source.
     *
     * @param random the source
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RandomChoices(@NotNull Random random) implements Choices {

        /**
         * Chooses a number uniformly.
         *
         * @param low least number, inclusive
         * @param high greatest number, inclusive
         * @return the number
         */
        @Override
        public int consumeInt(final int low, final int high) {
            return low + this.random.nextInt(high - low + 1);
        }
    }

    /**
     * Decisions from the input of the fuzzer, the least number once the input is used up.
     *
     * @param data input of the fuzzer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FuzzedChoices(@NotNull FuzzedDataProvider data) implements Choices {

        /**
         * Chooses a number from the input.
         *
         * @param low least number, inclusive
         * @param high greatest number, inclusive
         * @return the number
         */
        @Override
        public int consumeInt(final int low, final int high) {
            return this.data.consumeInt(low, high);
        }
    }
}
