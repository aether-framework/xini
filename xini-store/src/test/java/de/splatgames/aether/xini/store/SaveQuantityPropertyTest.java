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
     * Spells the expected literal without the code under test and compares it with the written one.
     *
     * <p>The units of the old literal spell the count with whole amounts, filled from the largest down, when they can.
     * Otherwise the count is one amount in the largest old unit in which the amount is at least one and a finite
     * decimal with at most three fraction digits, or as many as the old literal had. Otherwise it is one amount in the
     * largest unit that divides the count. Digit groups of the old literal are kept in the first amount of a literal
     * in the old units, and not carried into a unit the old literal does not have.
     *
     * @param sample generated sample
     * @param literal written literal
     */
    private static void judge(@NotNull final QuantityCorpus.Sample sample, @NotNull final String literal) {
        final List<String> units = new ArrayList<>();
        final Matcher unit = Pattern.compile("u[a-d]").matcher(sample.literal());
        while (unit.find()) {
            units.add(unit.group());
        }
        final Matcher fraction = Pattern.compile("\\.([0-9]+)").matcher(sample.literal());
        final int allowed = Math.max(3, fraction.find() ? fraction.group(1).length() : 0);
        final BigInteger count = sample.newCount();
        final Map<String, BigInteger> factors = sample.factors();

        String expected = wholeFill(count, units, factors);
        boolean oldUnits = true;
        if (expected == null) {
            String best = null;
            for (final String name : units) {
                final BigInteger factor = factors.get(name);
                if (count.abs().compareTo(factor) >= 0 && finiteIn(factor, count)
                        && amountIn(count, factor).scale() <= allowed
                        && (best == null || factor.compareTo(factors.get(best)) > 0)) {
                    best = name;
                }
            }
            if (best == null) {
                best = "ua";
                for (final Map.Entry<String, BigInteger> candidate : factors.entrySet()) {
                    if (divides(candidate.getValue(), count) && candidate.getValue().compareTo(factors.get(best)) > 0) {
                        best = candidate.getKey();
                    }
                }
            }
            expected = amountIn(count, factors.get(best)).toPlainString() + best;
            oldUnits = units.contains(best);
        }
        if (sample.literal().contains("_") && oldUnits) {
            final int start = expected.startsWith("-") ? 1 : 0;
            int end = start;
            while (end < expected.length() && Character.isDigit(expected.charAt(end))) {
                end++;
            }
            expected = expected.substring(0, start) + QuantityCorpus.grouped(expected.substring(start, end))
                    + expected.substring(end);
        }
        assertThat(literal).as("%s", sample).isEqualTo(expected);
    }

    /**
     * Spells a count with whole amounts in the given units, filled from the first.
     *
     * @param count count in base units
     * @param units unit names in written order
     * @param factors unit factors by name
     * @return the literal, or {@code null} when the units leave a remainder
     */
    @Nullable
    private static String wholeFill(@NotNull final BigInteger count, @NotNull final List<String> units,
                                    @NotNull final Map<String, BigInteger> factors) {
        if (count.signum() == 0) {
            return "0" + units.getLast();
        }
        final StringBuilder text = new StringBuilder(count.signum() < 0 ? "-" : "");
        BigInteger rest = count.abs();
        for (final String name : units) {
            final BigInteger amount = rest.divide(factors.get(name));
            rest = rest.mod(factors.get(name));
            if (amount.signum() != 0) {
                text.append(amount).append(name);
            }
        }
        return rest.signum() == 0 ? text.toString() : null;
    }

    /**
     * Divides a count by a factor whose quotient is a finite decimal.
     *
     * @param count count in base units
     * @param factor positive factor
     * @return the quotient without trailing zeros and without a negative scale
     */
    @NotNull
    private static BigDecimal amountIn(@NotNull final BigInteger count, @NotNull final BigInteger factor) {
        final BigDecimal amount = new BigDecimal(count).divide(new BigDecimal(factor)).stripTrailingZeros();
        return amount.scale() < 0 ? amount.setScale(0) : amount;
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
