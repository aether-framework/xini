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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a saved quantity loads as the requested count and that nothing but its literal changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SaveQuantityPropertyTest {

    /**
     * Deterministic generator seed.
     */
    private static final long RANDOM_SEED = 0x0C0A_57EDL;

    /**
     * Committed corpus resource prefix.
     */
    @NotNull
    private static final String SEED_PREFIX = "/de/splatgames/aether/xini/store/"
            + "SavePropertyFuzzTestInputs/respelledQuantityKeepsTheCount/";

    /**
     * A unit name of the generated type.
     */
    @NotNull
    private static final Pattern UNIT = Pattern.compile("u[a-d]");

    @Test
    @DisplayName("three hundred generated quantities are saved with the requested count")
    void checksGeneratedInputs() {
        final Random random = new Random(RANDOM_SEED);
        for (int index = 0; index < 300; index++) {
            final byte[] input = new byte[random.nextInt(QuantityCorpus.MAX_INPUT + 1)];
            random.nextBytes(input);
            check(input);
        }
    }

    @Test
    @DisplayName("every committed seed is saved with the spelling it was chosen for")
    void checksCommittedSeeds() {
        assertAll(
                () -> assertThat(respelled("single-unit")).isEqualTo("60ua -> 80ua"),
                () -> assertThat(respelled("compound")).isEqualTo("1uc600ua -> 2ub"),
                () -> assertThat(respelled("grouped")).isEqualTo("1_000ua -> 2_000ua"),
                () -> assertThat(respelled("fraction")).isEqualTo("2.5ub -> 60ub"),
                () -> assertThat(respelled("override-include")).isEqualTo("10uc -> 1210ua"),
                () -> assertThat(respelled("unsigned-max")).isEqualTo("5ua -> 18446744073709551615ua"));
    }

    /**
     * Checks one committed seed.
     *
     * @param seed seed name
     * @return old and new literal, separated by an arrow
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String respelled(@NotNull final String seed) throws IOException {
        try (InputStream input = Objects.requireNonNull(
                SaveQuantityPropertyTest.class.getResourceAsStream(SEED_PREFIX + seed), seed)) {
            final byte[] bytes = input.readNBytes(QuantityCorpus.MAX_INPUT);
            return QuantityCorpus.from(bytes).literal() + " -> " + check(bytes);
        }
    }

    /**
     * Saves one generated quantity and judges the bytes and the reloaded value.
     *
     * @param input generator input
     * @return new literal, or {@code null} when the requested count is the loaded one
     */
    @Nullable
    static String check(@NotNull final byte[] input) {
        final QuantityCorpus.Sample sample = QuantityCorpus.from(input);
        final Map<String, byte[]> files = bytes(sample.files());
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        final ResolvedEntry loaded = entry(state);
        final XiniType type = Objects.requireNonNull(loaded.declaredType(), "declared type");
        assertThat(carrier(loaded)).as("%s", sample).isEqualTo(XiniQuantity.of(type, sample.oldCount()));

        final XiniValue requested = XiniValue.of(XiniQuantity.of(type, sample.newCount()));
        final PlanResult operation = state.planner().planSet(XiniPath.of("k"), requested, ChangeLog.empty());
        if (sample.newCount().equals(sample.oldCount())) {
            assertThat(operation.outcome()).as("%s", sample).isEqualTo(PlanResult.Outcome.UNCHANGED);
            return null;
        }
        assertThat(operation.outcome()).as("%s %s", sample, operation.diagnostics())
                .isEqualTo(PlanResult.Outcome.PLANNED);
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                operation.applyTo(ChangeLog.empty()));
        assertThat(plan.hasErrors()).as("%s %s", sample, plan.diagnostics()).isFalse();
        assertThat(state.xiniStore().save(plan, XiniSaveOptions.defaults()).isSuccess()).isTrue();

        final Path path = state.path(state.planner().files().getFirst().resource());
        final byte[] savedBytes = state.store().bytes(path);
        final String saved = new String(savedBytes, StandardCharsets.UTF_8);
        assertThat(saved).startsWith(sample.prefix()).endsWith(sample.suffix());
        final String literal = saved.substring(sample.prefix().length(), saved.length() - sample.suffix().length());
        judge(sample, literal);

        files.put("app.xini", savedBytes);
        final ResolvedEntry reloaded = entry(SaveCorpus.load(files, "app.xini"));
        assertThat(carrier(reloaded)).as("%s", sample).isEqualTo(XiniQuantity.of(type, sample.newCount()));
        assertThat(reloaded.declaredType()).isEqualTo(type);
        return literal;
    }

    /**
     * Reads a literal without the code under test and compares count, unit and digit groups with the expectation.
     *
     * @param sample generated sample
     * @param literal written literal
     */
    private static void judge(@NotNull final QuantityCorpus.Sample sample, @NotNull final String literal) {
        assertThat(literal).as("%s", sample).matches("-?[0-9][0-9_]*u[a-d]");
        final String amount = literal.substring(0, literal.length() - 2);
        final String unit = literal.substring(literal.length() - 2);
        final String digits = amount.replace("_", "");
        assertThat(new BigInteger(digits).multiply(sample.factors().get(unit))).as("%s", sample)
                .isEqualTo(sample.newCount());

        assertThat(unit).as("%s", sample).isEqualTo(expectedUnit(sample));
        final String sign = digits.startsWith("-") ? "-" : "";
        assertThat(amount).as("%s", sample).isEqualTo(sample.literal().contains("_")
                ? sign + QuantityCorpus.grouped(digits.substring(sign.length())) : digits);
    }

    /**
     * Chooses the unit a save has to write: the old unit of a literal with one amount when it divides the count, the
     * base unit for any other count of zero, then the largest exact unit of the family of the old literal's first
     * unit, and otherwise the largest exact unit of the family of the base unit.
     *
     * @param sample generated sample
     * @return expected unit name
     */
    @NotNull
    private static String expectedUnit(@NotNull final QuantityCorpus.Sample sample) {
        final BigInteger count = sample.newCount();
        if (sample.unit() != null && divides(sample.factors().get(sample.unit()), count)) {
            return sample.unit();
        }
        if (count.signum() == 0) {
            return "ua";
        }
        final Map<String, Integer> families = families(sample.factors());
        final Matcher first = UNIT.matcher(sample.literal());
        assertThat(first.find()).as("%s", sample).isTrue();
        final int written = families.get(first.group());
        final String inFamily = largest(sample.factors(), families, written, count);
        return inFamily != null ? inFamily : Objects.requireNonNull(largest(sample.factors(), families, 0, count));
    }

    /**
     * Groups units: from the smallest factor up, a unit joins the first family whose largest member so far divides
     * its factor, and otherwise starts the next family.
     *
     * @param factors factors by unit name
     * @return family number by unit name, where the base unit is in family zero
     */
    @NotNull
    private static Map<String, Integer> families(@NotNull final Map<String, BigInteger> factors) {
        final Map<String, Integer> result = new LinkedHashMap<>();
        final List<BigInteger> largest = new ArrayList<>();
        factors.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(unit -> {
            int family = 0;
            while (family < largest.size() && !divides(largest.get(family), unit.getValue())) {
                family++;
            }
            if (family == largest.size()) {
                largest.add(unit.getValue());
            } else {
                largest.set(family, unit.getValue());
            }
            result.put(unit.getKey(), family);
        });
        return result;
    }

    /**
     * Finds the largest unit of one family that divides a count.
     *
     * @param factors factors by unit name
     * @param families family number by unit name
     * @param family family searched
     * @param count count in base units
     * @return unit name, or {@code null} when no unit of the family divides
     */
    @Nullable
    private static String largest(@NotNull final Map<String, BigInteger> factors,
                                  @NotNull final Map<String, Integer> families, final int family,
                                  @NotNull final BigInteger count) {
        return factors.entrySet().stream()
                .filter(unit -> families.get(unit.getKey()) == family && divides(unit.getValue(), count))
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    /**
     * Tests exact divisibility.
     *
     * @param factor positive factor
     * @param count count in base units
     * @return whether the factor divides the count
     */
    private static boolean divides(@NotNull final BigInteger factor, @NotNull final BigInteger count) {
        return count.mod(factor).signum() == 0;
    }

    /**
     * Reads the generated key.
     *
     * @param state loaded state
     * @return resolved entry
     */
    @NotNull
    private static ResolvedEntry entry(@NotNull final SaveCorpus.State state) {
        return Objects.requireNonNull(state.evaluator().get(XiniModelQueries.SNAPSHOT, state.load())
                .find(XiniPath.of("k")), "generated key");
    }

    /**
     * Returns the quantity of an entry, which compares by type and count and not by its spelling.
     *
     * @param entry resolved entry
     * @return quantity carrier
     */
    @NotNull
    private static XiniQuantity carrier(@NotNull final ResolvedEntry entry) {
        assertThat(entry.value()).isInstanceOf(XiniValue.Quantity.class);
        return ((XiniValue.Quantity) entry.value()).value();
    }

    /**
     * Encodes source texts.
     *
     * @param files source texts by file name
     * @return modifiable map of bytes by file name
     */
    @NotNull
    private static Map<String, byte[]> bytes(@NotNull final Map<String, String> files) {
        final Map<String, byte[]> result = new LinkedHashMap<>();
        files.forEach((name, text) -> result.put(name, text.getBytes(StandardCharsets.UTF_8)));
        return result;
    }
}
