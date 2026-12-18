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

import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests on generated files that a reload publishes only what the checks accept and loses no change without a report.
 *
 * <p>The files have a key budget, checks on single keys, on sums and on the number of keys, and keys that become
 * volatile and back. The changes set, insert and remove keys. The seeds are fixed, and a failure names the seed, the
 * files and the changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(90)
final class ReplayInvariantTest {

    /**
     * Number of generated configurations.
     */
    private static final int SEEDS = 150;

    /**
     * Reloads of each configuration.
     */
    private static final int RELOADS = 4;

    /**
     * Greatest number of keys, which the files alone do not exceed.
     */
    private static final int MAX_KEYS = 8;

    /**
     * Keys of the files and keys only the changes insert.
     */
    private static final int KEYS = 10;

    /**
     * Number of keys the files may have; the first two are always there.
     */
    private static final int FILE_KEYS = 6;

    /**
     * After every reload all checks hold, and every change is kept or reported.
     *
     * @param reports whether the executor reports its reads
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("every published state passes its checks, and every change is kept or reported")
    void publishedStatesPassTheirChecks(final boolean reports) {
        final Map<String, Integer> seen = new HashMap<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            run(new Random(seed), seed, reports, seen);
        }
        assertThat(seen.get("check")).as("changes a check dropped").isGreaterThan(100);
        assertThat(seen.get("budget")).as("changes the key budget dropped").isGreaterThan(20);
        assertThat(seen.get("modifier")).as("changes whose key became volatile or back").isGreaterThan(20);
        assertThat(seen.get("kept")).as("changes that were kept").isGreaterThan(200);
    }

    /**
     * Runs one seed.
     *
     * @param random the choices of the seed
     * @param seed the seed
     * @param reports whether the executor reports its reads
     * @param seen receives how many changes ended in which way
     */
    private static void run(@NotNull final Random random, final int seed, final boolean reports,
                            @NotNull final Map<String, Integer> seen) {
        Files current = Files.of(random, true);
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", current.text());
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build())
                .limits(XiniLimits.defaults().withMaxKeys(MAX_KEYS))
                .executor(setup -> new Told(ScriptExecutorFactory.inProcess().create(setup), reports)).build()
                .load(XiniSource.memory(files, "app.xini"));
        final Map<String, Integer> changes = new LinkedHashMap<>();
        for (int reload = 0; reload < RELOADS; reload++) {
            for (int step = random.nextInt(6); step >= 0; step--) {
                change(config, random, current.values(), changes);
            }
            final Files next = Files.of(random, false);
            files.put("app.xini", next.text());
            final XiniReloadResult result = config.tryReload(
                    ReloadOptions.defaults().keepPending().keepVolatile());
            final String shown = "seed " + seed + ", reload " + reload + "\n" + current.text() + changes + '\n'
                    + next.text() + result.render();
            if (!result.hasErrors()) {
                current = next;
                count(seen, result.render());
                for (final String key : changes.keySet()) {
                    assertThat(result.droppedChanges().contains(XiniPath.parse(key))
                            || Objects.equals(valueOf(config, key), changes.get(key)))
                            .as("%s is kept or reported\n%s", key, shown).isTrue();
                }
                result.droppedChanges().forEach(path -> changes.remove(path.toString()));
                changes.entrySet().removeIf(change ->
                        Objects.equals(next.values().get(change.getKey()), change.getValue()));
                seen.merge("kept", changes.size(), Integer::sum);
            }
            current.holds(config, shown);
        }
    }

    /**
     * Makes one change, which the configuration may refuse.
     *
     * @param config the configuration
     * @param random the choices
     * @param values the keys of the files with their values
     * @param changes receives the value of the key, or {@code null} for a removal, if it differs from the files
     */
    private static void change(@NotNull final XiniConfig config, @NotNull final Random random,
                               @NotNull final Map<String, Integer> values,
                               @NotNull final Map<String, Integer> changes) {
        final String key = "s.k" + random.nextInt(KEYS);
        try {
            if (random.nextInt(4) != 0) {
                config.set(key, random.nextInt(100));
            } else if (config.hasKey(key)) {
                config.remove(key);
            }
            changes.put(key, valueOf(config, key));
            if (Objects.equals(values.get(key), changes.get(key))) {
                changes.remove(key);
            }
        } catch (final XiniException | IllegalStateException refused) {
            assertThat(refused).hasMessageNotContaining("XINI3026");
        }
    }

    /**
     * Counts the reasons of the dropped changes.
     *
     * @param seen receives the numbers
     * @param rendered the rendered result of a reload
     */
    private static void count(@NotNull final Map<String, Integer> seen, @NotNull final String rendered) {
        final Map<String, String> reasons = Map.of("check", "with this change", "budget", "limited to 8 keys",
                "modifier", "volatile now", "back", "no longer volatile");
        reasons.forEach((name, text) ->
                seen.merge(name, rendered.split(text, -1).length - 1, Integer::sum));
    }

    /**
     * Returns the value of a key.
     *
     * @param config the configuration
     * @param key the key
     * @return its value, or {@code null} if there is none
     */
    @Nullable
    private static Integer valueOf(@NotNull final XiniConfig config, @NotNull final String key) {
        return config.hasKey(key) ? config.getInt(key) : null;
    }

    /**
     * Generated files.
     *
     * @param text the text
     * @param values the keys with their values
     * @param most bound of the number of keys
     * @param sum bound of the sum of two keys
     * @param single bound of one key, read by a check itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Files(@NotNull String text, @NotNull Map<String, Integer> values, int most, int sum, int single) {

        /**
         * Generates files.
         *
         * @param random the choices
         * @param wide whether the checks accept nearly every change
         * @return files whose checks nearly always pass
         */
        @NotNull
        static Files of(@NotNull final Random random, final boolean wide) {
            final Map<String, Integer> values = new LinkedHashMap<>();
            final StringBuilder text = new StringBuilder(400).append("#xini 1\n#scripts allow\n[s]\n");
            for (int key = 0; key < FILE_KEYS; key++) {
                if (key < 2 || random.nextBoolean()) {
                    final int value = random.nextInt(20);
                    values.put("s.k" + key, value);
                    text.append(random.nextInt(4) == 0 ? "volatile " : "").append('k').append(key)
                            .append(": int = ").append(value).append('\n');
                }
            }
            final int most = wide ? 50 : values.size() + 2 + random.nextInt(4);
            final int sum = wide ? 500 : 40 + random.nextInt(150);
            final int single = wide ? 500 : 20 + random.nextInt(100);
            text.append("cnt: int = ${ self.keys().len() }\nsum: int = ${ self.k0 + self.k1 }\n")
                    .append("check few = self.cnt <= ").append(most).append('\n')
                    .append("check low = self.sum <= ").append(sum).append('\n')
                    .append("check one = self.k1 <= ").append(single).append('\n')
                    .append("check both = self.sum + self.cnt <= ").append(sum).append(" + 9\n");
            return new Files(text.toString(), values, most, sum, single);
        }

        /**
         * Asserts that the checks hold, computed here from the values of the keys.
         *
         * @param config the configuration
         * @param shown what a failure shows
         */
        void holds(@NotNull final XiniConfig config, @NotNull final String shown) {
            int keys = 2;
            for (int key = 0; key < KEYS; key++) {
                keys += config.hasKey("s.k" + key) ? 1 : 0;
            }
            final int total = config.getInt("s.k0") + config.getInt("s.k1");
            assertThat(config.getInt("s.cnt")).as(shown).isEqualTo(keys).isLessThanOrEqualTo(this.most)
                    .isLessThanOrEqualTo(MAX_KEYS);
            assertThat(config.getInt("s.sum")).as(shown).isEqualTo(total).isLessThanOrEqualTo(this.sum);
            assertThat(config.getInt("s.k1")).as(shown).isLessThanOrEqualTo(this.single);
            assertThat(total + keys).as(shown).isLessThanOrEqualTo(this.sum + 9);
        }
    }

    /**
     * Runs scripts in the process and reports its reads or not.
     *
     * @param executor the executor that runs them
     * @param reportsReads whether it claims to report every read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Told(@NotNull ScriptExecutor executor, boolean reportsReads) implements ScriptExecutor {

        /**
         * Passes a request on.
         *
         * @param request the request
         * @return the response
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            return this.executor.execute(request);
        }

        /**
         * Closes the executor that runs the scripts.
         */
        @Override
        public void close() {
            this.executor.close();
        }
    }
}
