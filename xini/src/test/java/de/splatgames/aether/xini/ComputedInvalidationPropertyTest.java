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

import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a configuration whose computed keys were read before every change answers like a fresh one.
 *
 * <p>Each run applies a random sequence of {@code set} and {@code remove} to keys read through static paths, through
 * {@code root.get}, through {@code root.has} and through a section listing. After each step every computed key of the
 * warm configuration must equal that of a cold one, a fresh load with the same changes read once, and that of a fresh
 * load of a file that holds the changed values as its own text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class ComputedInvalidationPropertyTest {

    /**
     * Header of the file and its data section.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n[s]\n";

    /**
     * The readers of every kind in {@code p}.
     */
    private static final String READERS = "[p]\nsum: int = ${ root.s.x0 + root.s.x1 }\n"
            + "d: long = ${ match root.get(\"s.x2\") { Some(Value::Int(v)) => v, _ => -1L } }\n"
            + "e: long = ${ match root.get(\"s.x4\") { Some(Value::Int(v)) => v, _ => -1L } }\n"
            + "h: boolean = ${ root.has(\"s.x3\") }\n"
            + "k: int = ${ root.s.keys().len() }\n"
            + "c: long = ${ self.d + self.e + 1L }\n";

    /**
     * Computed keys compared after each step.
     */
    private static final List<String> COMPUTED = List.of("p.sum", "p.d", "p.e", "p.h", "p.k", "p.c");

    /**
     * Data keys that the steps set.
     */
    private static final List<String> DATA = List.of("x0", "x1", "x2", "x3", "x4");

    /**
     * Data keys that the steps may remove; the static readers keep theirs.
     */
    private static final Set<String> REMOVABLE = Set.of("x2", "x3", "x4");

    /**
     * Steps per run.
     */
    private static final int STEPS = 14;

    @ParameterizedTest
    @DisplayName("after each random set or remove every computed key equals a fresh evaluation")
    @ValueSource(longs = {1L, 7L, 42L, 2026L})
    void warmEqualsCold(final long seed) {
        final Random random = new Random(seed);
        final Map<String, Integer> values = new LinkedHashMap<>(Map.of("x0", 1, "x1", 2, "x2", 3, "x3", 4));
        final XiniConfig warm = load(text(values));
        final List<Consumer<XiniConfig>> steps = new ArrayList<>();
        assertThat(readAll(warm)).containsExactly("p.sum=Int[int 3]", "p.d=Int[long 3]", "p.e=Int[long -1]",
                "p.h=Bool[boolean true]", "p.k=Int[int 4]", "p.c=Int[long 3]");
        final String loaded = text(values);
        for (int step = 0; step < STEPS; step++) {
            final String key = DATA.get(random.nextInt(DATA.size()));
            final String path = "s." + key;
            final Consumer<XiniConfig> change;
            if (values.containsKey(key) && REMOVABLE.contains(key) && random.nextInt(3) == 0) {
                values.remove(key);
                change = config -> config.remove(path);
            } else {
                final int value = random.nextInt(100);
                values.put(key, value);
                change = config -> config.set(path, value);
            }
            change.accept(warm);
            steps.add(change);
            final XiniConfig cold = load(loaded);
            steps.forEach(applied -> applied.accept(cold));
            final List<String> fresh = readAll(load(text(values)));
            assertThat(readAll(warm)).as("seed %d, step %d, warm", seed, step).isEqualTo(fresh);
            assertThat(readAll(cold)).as("seed %d, step %d, cold", seed, step).isEqualTo(fresh);
        }
    }

    /**
     * Writes the file that holds some data values as its own text.
     *
     * @param values data values by key name
     * @return the file text
     */
    @NotNull
    private static String text(@NotNull final Map<String, Integer> values) {
        final StringBuilder text = new StringBuilder(HEAD);
        values.forEach((name, value) -> text.append(name).append(": int = ").append(value).append('\n'));
        return text.append(READERS).toString();
    }

    /**
     * Loads a text with a loader that grants its scripts.
     *
     * @param text file text
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text));
    }

    /**
     * Reads every computed key.
     *
     * @param config the configuration
     * @return one outcome per key: its value, or the code of its failure
     */
    @NotNull
    private static List<String> readAll(@NotNull final XiniConfig config) {
        final List<String> outcomes = new ArrayList<>(COMPUTED.size());
        for (final String path : COMPUTED) {
            try {
                outcomes.add(path + '=' + config.getValue(path));
            } catch (final XiniScriptFailedException failure) {
                outcomes.add(path + " failed " + failure.code());
            }
        }
        return outcomes;
    }
}
