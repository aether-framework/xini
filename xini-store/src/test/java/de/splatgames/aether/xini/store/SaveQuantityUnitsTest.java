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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies through a planned and written save which units a changed quantity or size is saved in.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SaveQuantityUnitsTest {

    /**
     * Declaration every file of this test starts with.
     */
    @NotNull
    private static final String UNITS = "#xini 1\nunit Mass: long { mg = 1, g = 1000mg, kg = 1000g }\n";

    @Test
    @DisplayName("an equal quantity in another unit is no change, and the file keeps its literal")
    void anEqualQuantityInAnotherUnitChangesNothing() {
        assertAll(
                () -> assertThat(saved(UNITS + "k: Mass = 1.5kg\n",
                        type -> XiniValue.of(XiniQuantity.parse(type, "1500g")))).isNull(),
                () -> assertThat(saved(UNITS + "k: Mass = 1.5kg\n",
                        type -> XiniValue.of(XiniQuantity.of(type, 1_500, "g")))).isNull(),
                () -> assertThat(saved(UNITS + "k: Mass = 1.5kg\n",
                        type -> XiniValue.of(XiniQuantity.of(type, 1_500_000)))).isNull(),
                () -> assertThat(saved(UNITS + "k: Mass = 1.5kg\n",
                        type -> XiniValue.of(XiniQuantity.parse(type, "1501g"))))
                        .isEqualTo(UNITS + "k: Mass = 1501g\n"));
    }

    @Test
    @DisplayName("a quantity with a unit of its own keeps it over a grouped old literal")
    void aGroupedOldLiteralDoesNotOverrideTheUnitOfTheValue() {
        assertAll(
                () -> assertThat(saved(UNITS + "k: Mass = 1_000kg\n",
                        type -> XiniValue.of(XiniQuantity.parse(type, "1.2345kg"))))
                        .isEqualTo(UNITS + "k: Mass = 1.2345kg\n"),
                () -> assertThat(saved(UNITS + "k: Mass = 1000kg\n",
                        type -> XiniValue.of(XiniQuantity.parse(type, "1.2345kg"))))
                        .isEqualTo(UNITS + "k: Mass = 1.2345kg\n"));
    }

    @Test
    @DisplayName("an amount below one is written in the old unit only when the old literal had one")
    void anAmountBelowOneNeedsAnOldAmountBelowOne() {
        assertAll(
                () -> assertThat(saved(UNITS + "k: Mass = 0.5kg\n",
                        type -> XiniValue.of(XiniQuantity.of(type, 1_000))))
                        .isEqualTo(UNITS + "k: Mass = 0.001kg\n"),
                () -> assertThat(saved(UNITS + "k: Mass = 0.5kg\n",
                        type -> XiniValue.of(XiniQuantity.of(type, 250_000))))
                        .isEqualTo(UNITS + "k: Mass = 0.25kg\n"),
                () -> assertThat(saved(UNITS + "k: Mass = 1kg\n",
                        type -> XiniValue.of(XiniQuantity.of(type, 250_000))))
                        .isEqualTo(UNITS + "k: Mass = 250g\n"));
    }

    @Test
    @DisplayName("the elements of a list over several lines and the values of a map keep the units they had")
    void listsAndMapsKeepTheUnitsInEveryLayout() {
        final Function<XiniType, XiniValue> two = type -> {
            final XiniType mass = Objects.requireNonNull(type.elementType(), "element type");
            return new XiniValue.ListValue(List.of(XiniValue.of(XiniQuantity.of(mass, 2_500_000)),
                    XiniValue.of(XiniQuantity.of(mass, 3_000_000))), type, null);
        };
        final Function<XiniType, XiniValue> one = type -> {
            final XiniType mass = Objects.requireNonNull(type.valueType(), "value type");
            return new XiniValue.MapValue(Map.of("a", XiniValue.of(XiniQuantity.of(mass, 2_500_000))), type, null);
        };
        final Function<XiniType, XiniValue> sizes = type -> new XiniValue.ListValue(
                List.of(XiniValue.ofSize(2_500_000), XiniValue.ofSize(1_536)), type, null);
        assertAll(
                () -> assertThat(saved(UNITS + "k: List<Mass> = [1.5kg, 1kg]\n", two))
                        .isEqualTo(UNITS + "k: List<Mass> = [2.5kg, 3kg]\n"),
                () -> assertThat(saved(UNITS + "k: List<Mass> = [\n    1.5kg,\n    1kg\n]\n", two))
                        .isEqualTo(UNITS + "k: List<Mass> = [\n    2.5kg,\n    3kg\n]\n"),
                () -> assertThat(saved(UNITS + "k: List<Mass> = [1.5kg, 1kg,]\n", two))
                        .isEqualTo(UNITS + "k: List<Mass> = [2.5kg, 3kg]\n"),
                () -> assertThat(saved(UNITS + "k: Map<string, Mass> = { \"a\" = 1.5kg }\n", one))
                        .isEqualTo(UNITS + "k: Map<string, Mass> = { a = 2.5kg }\n"),
                () -> assertThat(saved(UNITS + "k: List<size> = [10MB, 1KiB]\n", sizes))
                        .isEqualTo(UNITS + "k: List<size> = [2.5MB, 1.5KiB]\n"),
                () -> assertThat(saved(UNITS + "k: size = 10MB\n", type -> XiniValue.ofSize(2_500_000)))
                        .isEqualTo(UNITS + "k: size = 2.5MB\n"));
    }

    /**
     * Sets the key {@code k} of one file and saves.
     *
     * @param source the text of the file
     * @param value makes the requested value from the declared type of the key
     * @return the saved text, or {@code null} when the planner reports no change
     */
    @Nullable
    private static String saved(@NotNull final String source,
                                @NotNull final Function<XiniType, XiniValue> value) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("app.xini", source.getBytes(StandardCharsets.UTF_8));
        final SaveCorpus.State state = SaveCorpus.load(files, "app.xini");
        final ResolvedEntry loaded = Objects.requireNonNull(state.evaluator()
                .get(XiniModelQueries.SNAPSHOT, state.load()).find(XiniPath.of("k")), "key");
        final XiniType type = Objects.requireNonNull(loaded.declaredType(), "declared type");
        final PlanResult operation = state.planner().planSet(XiniPath.of("k"), value.apply(type),
                ChangeLog.empty());
        if (operation.outcome() == PlanResult.Outcome.UNCHANGED) {
            return null;
        }
        assertThat(operation.outcome()).as("%s", operation.diagnostics()).isEqualTo(PlanResult.Outcome.PLANNED);
        final SavePlan plan = state.xiniStore().plan(state.evaluator(), state.load(),
                operation.applyTo(ChangeLog.empty()));
        assertThat(plan.hasErrors()).as("%s", plan.diagnostics()).isFalse();
        assertThat(state.xiniStore().save(plan, XiniSaveOptions.defaults()).isSuccess()).isTrue();
        return new String(state.store().bytes(state.path(state.planner().files().getFirst().resource())),
                StandardCharsets.UTF_8);
    }
}
