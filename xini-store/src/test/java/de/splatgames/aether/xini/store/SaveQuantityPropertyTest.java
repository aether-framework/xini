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
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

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
                () -> assertThat(respelled("compound")).isEqualTo("1uc600ua -> 40ua"),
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
     * <p>The expected unit is the old literal's unit when the new count is a finite decimal in it. An old compound
     * literal always names the base unit {@code ua}, the smallest of its units, which holds every count. Otherwise the
     * expected unit is the largest that divides the count.
     *
     * @param sample generated sample
     * @param literal written literal
     */
    private static void judge(@NotNull final QuantityCorpus.Sample sample, @NotNull final String literal) {
        assertThat(literal).as("%s", sample).matches("-?[0-9][0-9_]*(\\.[0-9]*[1-9])?u[a-d]");
        final String amount = literal.substring(0, literal.length() - 2);
        final String unit = literal.substring(literal.length() - 2);
        final String digits = amount.replace("_", "");
        assertThat(new BigDecimal(digits).multiply(new BigDecimal(sample.factors().get(unit)))).as("%s", sample)
                .isEqualByComparingTo(new BigDecimal(sample.newCount()));

        String expectedUnit = "ua";
        if (sample.unit() != null && finiteIn(sample.factors().get(sample.unit()), sample.newCount())) {
            expectedUnit = sample.unit();
        } else if (sample.unit() != null && sample.newCount().signum() != 0) {
            for (final Map.Entry<String, BigInteger> candidate : sample.factors().entrySet()) {
                if (divides(candidate.getValue(), sample.newCount())
                        && candidate.getValue().compareTo(sample.factors().get(expectedUnit)) > 0) {
                    expectedUnit = candidate.getKey();
                }
            }
        }
        assertThat(unit).as("%s", sample).isEqualTo(expectedUnit);
        final String sign = digits.startsWith("-") ? "-" : "";
        final int point = digits.indexOf('.');
        final String whole = point < 0 ? digits.substring(sign.length()) : digits.substring(sign.length(), point);
        final String fraction = point < 0 ? "" : digits.substring(point);
        assertThat(amount).as("%s", sample).isEqualTo(sample.literal().contains("_")
                ? sign + QuantityCorpus.grouped(whole) + fraction : digits);
    }

    /**
     * Tests whether a count divided by a factor has a finite decimal expansion.
     *
     * @param factor positive factor
     * @param count count in base units
     * @return whether the exact quotient is a finite decimal
     */
    private static boolean finiteIn(@NotNull final BigInteger factor, @NotNull final BigInteger count) {
        try {
            final BigDecimal quotient = new BigDecimal(count).divide(new BigDecimal(factor));
            return quotient.signum() == count.signum();
        } catch (final ArithmeticException nonTerminating) {
            return false;
        }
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
