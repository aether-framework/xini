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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes live mutation sequences against an independent value and modification model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveEditFuzzTest {

    /**
     * Maximum bytes interpreted as operations in one invocation.
     */
    private static final int MAX_BYTES = 4_096;

    /**
     * Paths selected by input bytes.
     */
    private static final List<String> PATHS = List.of(
            "a", "b", "c", "d", "locked", "temporary", "password", "e",
            "new0", "new1", "new2", "new3");

    /**
     * Loaded fixture values in declaration order.
     */
    private static final Map<String, String> BASE = base();

    @FuzzTest(maxDuration = "10s")
    @DisplayName("operations agree with independent model")
    void operationsAgreeWithIndependentModel(@NotNull final byte[] input) {
        final byte[] data = input.length <= MAX_BYTES ? input : Arrays.copyOf(input, MAX_BYTES);
        final XiniConfig config = Xini.parse("""
                #xini 1
                a = "A"
                b = "B"
                c = "C"
                d = "D"
                read-only locked = "fixed"
                volatile temporary = "temporary-base"
                secret password = "secret-base"
                e = "E"
                """);
        final Model model = new Model();
        int offset = 0;
        while (offset + 2 < data.length) {
            final int operation = Byte.toUnsignedInt(data[offset]) % 6;
            final String first = PATHS.get(Byte.toUnsignedInt(data[offset + 1]) % PATHS.size());
            final String second = PATHS.get(Byte.toUnsignedInt(data[offset + 2]) % PATHS.size());
            final String value = value(first, data[offset + 2]);
            switch (operation) {
                case 0 -> applySet(config, model, first, value);
                case 1 -> applyRemove(config, model, first);
                case 2 -> applyReset(config, model, first);
                case 3 -> applyEdit(config, model, first, second, value);
                case 4 -> applyRollback(config, first, value);
                case 5 -> {
                    config.discardChanges();
                    model.discard();
                }
                default -> throw new AssertionError("unreachable operation");
            }
            check(config, model);
            offset += 3;
        }
    }

    /**
     * Applies one direct set to the facade and model.
     *
     * @param config live configuration
     * @param model independent model
     * @param path selected path
     * @param value selected value
     */
    private static void applySet(@NotNull final XiniConfig config, @NotNull final Model model,
                                 @NotNull final String path, @NotNull final String value) {
        try {
            config.set(path, value);
            assertThat(model.set(path, value)).as("successful set is model-writable").isTrue();
        } catch (final XiniException failure) {
            assertPlannedRefusal(failure, path, model.secret());
            assertThat(model.set(path, value)).as("refused set is model-read-only").isFalse();
        }
    }

    /**
     * Applies one direct removal to the facade and model.
     *
     * @param config live configuration
     * @param model independent model
     * @param path selected path
     */
    private static void applyRemove(@NotNull final XiniConfig config, @NotNull final Model model,
                                    @NotNull final String path) {
        try {
            config.remove(path);
            assertThat(model.remove(path)).as("successful removal is model-writable").isTrue();
        } catch (final XiniException failure) {
            assertPlannedRefusal(failure, path, model.secret());
            assertThat(model.remove(path)).as("refused removal is model-read-only").isFalse();
        }
    }

    /**
     * Applies one direct reset to the facade and model.
     *
     * @param config live configuration
     * @param model independent model
     * @param path selected path
     */
    private static void applyReset(@NotNull final XiniConfig config, @NotNull final Model model,
                                   @NotNull final String path) {
        try {
            config.reset(path);
            assertThat(model.reset(path)).as("successful reset is model-writable").isTrue();
        } catch (final XiniException failure) {
            assertPlannedRefusal(failure, path, model.secret());
            assertThat(model.reset(path)).as("refused reset is model-read-only").isFalse();
        }
    }

    /**
     * Applies a two-set transaction and models commit or complete refusal.
     *
     * @param config live configuration
     * @param model independent model
     * @param first first selected path
     * @param second second selected path
     * @param value selected value prefix
     */
    private static void applyEdit(@NotNull final XiniConfig config, @NotNull final Model model,
                                  @NotNull final String first, @NotNull final String second,
                                  @NotNull final String value) {
        final String secondValue = value(second, (byte) value.hashCode());
        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set(first, value);
            transaction.set(second, secondValue);
        });
        final Model candidate = model.copy();
        final boolean writable = candidate.set(first, value) && candidate.set(second, secondValue);
        assertThat(result.hasErrors()).isEqualTo(!writable);
        if (writable) {
            model.replace(candidate);
        } else {
            assertThat(result.codes()).containsExactly("XINI4000");
            assertThat(result.render()).doesNotContain(model.secret());
        }
    }

    /**
     * Executes a rolled-back edit, which must never alter the model.
     *
     * @param config live configuration
     * @param path selected path
     * @param value selected value
     */
    private static void applyRollback(@NotNull final XiniConfig config, @NotNull final String path,
                                      @NotNull final String value) {
        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set(path, value);
            transaction.rollback();
        });
        if (path.equals("locked")) {
            assertThat(result.codes()).containsExactly("XINI4000");
        } else {
            assertThat(result.hasErrors()).isFalse();
            assertThat(result.changed()).isFalse();
        }
    }

    /**
     * Checks all observable values and modification views after one operation.
     *
     * @param config live configuration
     * @param model independent model
     */
    private static void check(@NotNull final XiniConfig config, @NotNull final Model model) {
        for (final String path : PATHS) {
            final boolean present = model.values.containsKey(path);
            assertThat(config.has(path)).as("presence of %s", path).isEqualTo(present);
            if (present) {
                assertThat(config.getString(path)).as("value of %s", path).isEqualTo(model.values.get(path));
            }
            assertThat(config.isModified(path)).as("modification of %s", path)
                    .isEqualTo(model.pending.contains(path) || model.volatilePaths.contains(path));
        }
        final String secretEntry = config.has("password") ? config.entry("password").toString() : "";
        assertAll(
                () -> assertThat(config.hasUnsavedChanges()).isEqualTo(!model.pending.isEmpty()),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactlyElementsOf(model.pending),
                () -> assertThat(secretEntry).doesNotContain(model.secret()),
                () -> assertThat(config.toMap().toString()).doesNotContain(model.secret()));
    }

    /**
     * Checks that a caught mutation failure is the sole modeled read-only refusal and masks the current secret.
     *
     * @param failure caught XINI failure
     * @param path selected path
     * @param secret current secret value
     */
    private static void assertPlannedRefusal(@NotNull final XiniException failure, @NotNull final String path,
                                             @NotNull final String secret) {
        assertAll(
                () -> assertThat(path).isEqualTo("locked"),
                () -> assertThat(failure.code()).isEqualTo("XINI4000"),
                () -> assertThat(failure.getMessage()).doesNotContain(secret));
    }

    /**
     * Produces a bounded string value, using a recognizable marker only for the secret path.
     *
     * @param path selected path
     * @param selector value selector
     * @return selected value
     */
    @NotNull
    private static String value(@NotNull final String path, final byte selector) {
        final int number = Byte.toUnsignedInt(selector);
        return path.equals("password") ? "S3cr3tMarker" + number + "Zz" : "value-" + number;
    }

    /**
     * Creates the ordered loaded-value model.
     *
     * @return loaded values
     */
    @NotNull
    private static Map<String, String> base() {
        final Map<String, String> values = new LinkedHashMap<>();
        values.put("a", "A");
        values.put("b", "B");
        values.put("c", "C");
        values.put("d", "D");
        values.put("locked", "fixed");
        values.put("temporary", "temporary-base");
        values.put("password", "secret-base");
        values.put("e", "E");
        return Map.copyOf(values);
    }

    /**
     * Mutable independent oracle confined to one fuzz invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Current visible values.
         */
        @NotNull
        private final Map<String, String> values;

        /**
         * Persistent paths in first-change order.
         */
        @NotNull
        private final Set<String> pending;

        /**
         * Modified volatile paths.
         */
        @NotNull
        private final Set<String> volatilePaths;

        /**
         * Creates the base model.
         */
        private Model() {
            this(new LinkedHashMap<>(BASE), new LinkedHashSet<>(), new LinkedHashSet<>());
        }

        /**
         * Creates a model from copied mutable collections.
         *
         * @param values visible values
         * @param pending persistent paths
         * @param volatilePaths volatile paths
         */
        private Model(@NotNull final Map<String, String> values, @NotNull final Set<String> pending,
                      @NotNull final Set<String> volatilePaths) {
            this.values = values;
            this.pending = pending;
            this.volatilePaths = volatilePaths;
        }

        /**
         * Applies a modeled set.
         *
         * @param path path to set
         * @param value replacement value
         * @return whether the path is writable
         */
        private boolean set(@NotNull final String path, @NotNull final String value) {
            if (path.equals("locked")) {
                return false;
            }
            this.values.put(path, value);
            if (path.equals("temporary")) {
                update(this.volatilePaths, path, !value.equals(BASE.get(path)));
            } else {
                update(this.pending, path, !value.equals(BASE.get(path)));
            }
            return true;
        }

        /**
         * Applies a modeled removal.
         *
         * @param path path to remove
         * @return whether the path is writable
         */
        private boolean remove(@NotNull final String path) {
            if (path.equals("locked")) {
                return false;
            }
            this.values.remove(path);
            if (path.equals("temporary")) {
                this.volatilePaths.add(path);
            } else {
                update(this.pending, path, BASE.containsKey(path));
            }
            return true;
        }

        /**
         * Applies a modeled reset.
         *
         * @param path path to reset
         * @return whether the path is writable
         */
        private boolean reset(@NotNull final String path) {
            if (path.equals("locked")) {
                return false;
            }
            if (BASE.containsKey(path)) {
                this.values.put(path, BASE.get(path));
            } else {
                this.values.remove(path);
            }
            this.pending.remove(path);
            this.volatilePaths.remove(path);
            return true;
        }

        /**
         * Discards persistent modifications and keeps volatile modifications.
         */
        private void discard() {
            for (final String path : this.pending) {
                if (BASE.containsKey(path)) {
                    this.values.put(path, BASE.get(path));
                } else {
                    this.values.remove(path);
                }
            }
            this.pending.clear();
        }

        /**
         * Returns an independently mutable copy.
         *
         * @return copied model
         */
        @NotNull
        private Model copy() {
            return new Model(new LinkedHashMap<>(this.values), new LinkedHashSet<>(this.pending),
                    new LinkedHashSet<>(this.volatilePaths));
        }

        /**
         * Replaces this model with one committed candidate.
         *
         * @param candidate committed candidate
         */
        private void replace(@NotNull final Model candidate) {
            this.values.clear();
            this.values.putAll(candidate.values);
            this.pending.clear();
            this.pending.addAll(candidate.pending);
            this.volatilePaths.clear();
            this.volatilePaths.addAll(candidate.volatilePaths);
        }

        /**
         * Returns the current secret value.
         *
         * @return current typed secret
         */
        @NotNull
        private String secret() {
            return this.values.getOrDefault("password", "secret-base");
        }

        /**
         * Adds or removes one set member.
         *
         * @param paths target set
         * @param path member
         * @param present whether the member should be present
         */
        private static void update(@NotNull final Set<String> paths, @NotNull final String path,
                                   final boolean present) {
            if (present) {
                paths.add(path);
            } else {
                paths.remove(path);
            }
        }
    }
}
