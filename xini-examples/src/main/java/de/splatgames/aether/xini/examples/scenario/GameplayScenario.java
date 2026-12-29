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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Reads and writes values of a quantity type that the file declares with units of its own.
 *
 * <p>{@code game.xini} declares {@code unit Ticks: long { t = 1, sec = 20t, minute = 60sec }} and three keys of that
 * type, plus an untyped {@code delay = 40t}. A quantity holds its type and a count in base units; its text uses the
 * units it was written with, and one made from a count the largest unit that holds the count exactly. Strict getters
 * never read a quantity as a number and never read untyped text as a quantity, both fail with {@code XINI5001}; the
 * lenient view does both. The loader registers the record {@link Ticks} for the type, so the record is read and
 * written in place of the quantity, also as a component of a bound record. {@link Rules} has no component for
 * {@code delay}, which is read on its own, so the section is bound with {@code ignoreUnknownKeys()}; without it
 * binding fails with {@code XINI5053}. A written quantity is saved in its base unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GameplayScenario {

    // @formatter:off
    // @start region="scenarioQuantityTypes"
    /**
     * A count of game ticks, registered for the quantity type {@code Ticks}.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }

    /**
     * The rules of the {@code gameplay} section: two registered records and one plain quantity.
     *
     * @param respawn delay before a respawn
     * @param payday interval between two paydays
     * @param grace time before an idle player is removed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Rules(@NotNull Ticks respawn, @NotNull Ticks payday, @NotNull XiniQuantity grace) {
    }
    // @end
    // @formatter:on

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private GameplayScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code game.xini}, reads its quantities in every form, sets two of them and saves the file.
     *
     * @param file the game file to load and save
     * @return the respawn count, its whole seconds and its text, the grace as written and as text, the payday count,
     *     the grace count of the bound rules, the respawn count read leniently, and the count of the untyped delay
     * @throws de.splatgames.aether.xini.exception.XiniException if the file cannot be loaded or saved
     */
    @NotNull
    public static List<Object> gameplay(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioQuantities"
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(file);

        final XiniQuantity respawn = config.getQuantity("gameplay.respawn");
        final XiniQuantity grace = config.getQuantity("gameplay.grace");
        final Ticks payday = config.get("gameplay.payday", Ticks.class);
        final Rules rules = config.bind("gameplay", Rules.class,
                BindOptions.defaults().ignoreUnknownKeys());            // delay is read below
        final XiniQuantity delay = config.lenient().getQuantity("gameplay.delay", respawn.type()); // untyped text
        final List<Object> read = List.of(
                respawn.count(),                                // 60, in base units
                respawn.toUnit("sec"),                          // 3
                respawn.text(),                                 // 60t, as written
                config.getString("gameplay.grace"),             // 1minute30sec, as written
                grace.text(),                                   // 1minute30sec
                payday.count(),                                 // 12000
                rules.grace().count(),                          // 1800
                config.lenient().getLong("gameplay.respawn"),   // 60
                delay.count());                                 // 40

        config.set("gameplay.respawn", respawn.withCount(80));  // saved as: respawn: Ticks = 80t
        config.set("gameplay.payday", new Ticks(1_210));         // saved as: payday:  Ticks = 1210t
        config.save();
        return read;
        // @end
        // @formatter:on
    }
}
