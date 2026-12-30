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
package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Provides compiled examples of reading and writing values whose type has units of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuantityExamples {

    // @formatter:off
    // @start region="quantityTicksRecord"
    /**
     * Application record holding a count of ticks.
     *
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ticks(long count) {
    }
    // @end
    // @formatter:on

    /**
     * Application record with a component of a registered quantity record.
     *
     * @param respawn delay before a respawn
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Wave(@NotNull Ticks respawn) {
    }

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private QuantityExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads a quantity without a record.
     *
     * @return the count in the base unit and the name of the type
     */
    @NotNull
    public static List<Object> quantityCount() {
        // @formatter:off
        // @start region="quantityCount"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
                respawn: Ticks = 1minute30sec
                """);
        final XiniQuantity respawn = config.getQuantity("respawn");
        return List.of(respawn.count(), respawn.type().name());
        // @end
        // @formatter:on
    }

    /**
     * Reads a quantity as one exact amount in a unit that the file writes.
     *
     * @return the plain amount and the name of its unit
     * @since 0.2.0
     */
    @NotNull
    public static List<Object> quantityAmountRead() {
        // @formatter:off
        // @start region="quantityAmountRead"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
                respawn: Ticks = 1minute30sec
                """);
        final XiniQuantity.Amount respawn = config.getQuantity("respawn").amount();
        return List.of(respawn.value().toPlainString(), respawn.unit());
        // @end
        // @formatter:on
    }

    /**
     * Uses all three lookup forms for a quantity.
     *
     * @return count, type name, and whether the fallback and the nullable form answered for absent keys
     */
    @NotNull
    public static List<Object> quantityTriad() {
        // @formatter:off
        // @start region="quantityTriad"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
                respawn: Ticks = 1minute30sec
                """);
        final XiniQuantity respawn = config.getQuantity("respawn");
        final XiniQuantity grace = config.getQuantity("grace", respawn);
        final XiniQuantity delay = config.findQuantity("delay");
        return List.of(respawn.count(), respawn.type().name(), grace.equals(respawn), delay == null);
        // @end
        // @formatter:on
    }

    /**
     * Reads untyped text as a quantity of a type that the file declares.
     *
     * @return count in base units
     */
    public static long quantityLenient() {
        // @formatter:off
        // @start region="quantityLenient"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                delay = 40T
                """);
        final XiniType ticks = config.snapshot().findQuantityType("Ticks");
        return config.lenient().getQuantity("delay", ticks).count();
        // @end
        // @formatter:on
    }

    /**
     * Lists the quantity types of a configuration.
     *
     * @return name and base type of every declared type
     */
    @NotNull
    public static List<String> quantityTypes() {
        // @formatter:off
        // @start region="declaredQuantityTypes"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                unit Health: int { hp = 1, heart = 2hp }
                """);
        final List<String> names = new ArrayList<>();
        for (final XiniType type : config.snapshot().quantityTypes()) {
            names.add(type.name() + " over " + type.baseType().name());
        }
        return names;
        // @end
        // @formatter:on
    }

    /**
     * Registers a record for a quantity type with the loader and reads it.
     *
     * @return counts of a key and of both list elements
     */
    @NotNull
    public static List<Long> quantityRegistration() {
        // @formatter:off
        // @start region="quantityRegistration"
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(XiniSource.text("wave.xini", """
                        #xini 1
                        unit Ticks: long { t = 1, sec = 20t }
                        respawn: Ticks = 3sec
                        delays: List<Ticks> = [1sec, 40t]
                        """));
        final Ticks respawn = config.get("respawn", Ticks.class);
        final List<Ticks> delays = config.getList("delays", Ticks.class);
        return List.of(respawn.count(), delays.get(0).count(), delays.get(1).count());
        // @end
        // @formatter:on
    }

    /**
     * Reads a record through a quantity codec and through binding options.
     *
     * @return the count read both ways
     */
    @NotNull
    public static List<Long> quantityCodecs() {
        // @formatter:off
        // @start region="quantityCodecs"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                respawn: Ticks = 3sec
                """);
        final Ticks direct = config.get("respawn", XiniCodecs.quantityOf("Ticks", Ticks.class));
        final Wave wave = config.bind(Wave.class, BindOptions.defaults().withQuantity("Ticks", Ticks.class));
        return List.of(direct.count(), wave.respawn().count());
        // @end
        // @formatter:on
    }

    /**
     * Writes a registered record and a changed quantity, and saves them.
     *
     * @return the saved file
     */
    @NotNull
    public static String quantityWrite() {
        // @formatter:off
        // @start region="quantityWrite"
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("wave.xini", """
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                respawn: Ticks = 3sec
                delay: Ticks = 40t
                """));
        final XiniConfig config = Xini.loader()
                .quantity("Ticks", Ticks.class)
                .load(XiniSource.memory(files, "wave.xini"));
        config.set("respawn", new Ticks(80));
        config.set("delay", config.getQuantity("delay").withCount(50));
        config.save();
        return String.valueOf(files.text("wave.xini"));
        // @end
        // @formatter:on
    }

    /**
     * Declares a schema key of a quantity type, checks a file with it and sets the key.
     *
     * @return the new count and its literal
     */
    @NotNull
    public static List<Object> quantityKey() {
        // @formatter:off
        // @start region="quantityKey"
        final XiniKey<XiniQuantity> respawn = XiniKey.ofQuantity("respawn", "Ticks");
        final XiniConfig config = Xini.loader()
                .schema(XiniSchema.of(respawn))
                .load(XiniSource.text("wave.xini", """
                        #xini 1
                        unit Ticks: long { t = 1, sec = 20t }
                        respawn: Ticks = 3sec
                        """));
        config.set(respawn, config.get(respawn).withCount(100));
        return List.of(config.get(respawn).count(), config.get(respawn).toString());
        // @end
        // @formatter:on
    }

    /**
     * Reads a quantity from a key whose file gives it no quantity type.
     *
     * @return the code and the message of the refusal
     */
    @NotNull
    public static List<String> quantityUndeclared() {
        // @formatter:off
        // @start region="quantityUndeclared"
        final XiniConfig config = Xini.parse("""
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                respawn = 3sec
                """);
        try {
            return List.of(String.valueOf(config.getQuantity("respawn").count()));
        } catch (final XiniTypeException exception) {
            return List.of(exception.code(), exception.getMessage());
        }
        // @end
        // @formatter:on
    }
}
