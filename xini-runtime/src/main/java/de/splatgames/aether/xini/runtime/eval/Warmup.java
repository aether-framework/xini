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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Initialises the classes of run-time values while the stack is still shallow.
 *
 * <p>A class whose static initialiser runs out of stack stays unusable until the process ends. On a thread whose stack
 * size nobody promised, a script could therefore break every script after it. Converting one value of each kind both
 * ways and using what ends a run executes these initialisers before any script does. The classes compiled code needs
 * are initialised by the compiler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Warmup {

    /**
     * Type of the converted struct.
     */
    @NotNull
    private static final String STRUCT = "Warm";

    /**
     * Declarations of a load without declared types.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final ValueShapes NO_TYPES = new ValueShapes() {

        /**
         * Returns no variant.
         *
         * @param declaration any item
         * @return empty list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<TypeTable.Variant> variants(@NotNull final XiniSymbol.Item declaration) {
            return List.of();
        }

        /**
         * Returns no module.
         *
         * @param type any type
         * @return {@code null}
         */
        @Nullable
        @Override
        public String moduleOf(@NotNull final CheckType type) {
            return null;
        }
    };

    /**
     * Prevents construction of the warm-up.
     *
     * @throws AssertionError always
     */
    private Warmup() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts one value of every kind to its run-time form and back.
     */
    static void run() {
        final XiniType struct = XiniType.named(STRUCT);
        final VariantTypes layouts = (declared, variant) -> new VariantTypes.Layout(true, 0, List.of(XiniType.INT));
        final XiniValue one = XiniValue.of(1);
        convert(one, XiniType.INT, layouts);
        convert(XiniValue.of(1L), XiniType.LONG, layouts);
        convert(XiniValue.of(1.5), XiniType.DOUBLE, layouts);
        convert(XiniValue.of(true), XiniType.BOOLEAN, layouts);
        convert(XiniValue.of("a"), XiniType.STRING, layouts);
        convert(XiniValue.of(List.of(one)), XiniType.listOf(XiniType.INT), layouts);
        convert(XiniValue.of(Map.of("a", one)), XiniType.mapOf(XiniType.INT), layouts);
        convert(new XiniValue.Struct(struct, STRUCT, List.of(one)), struct, layouts);
        convert(one, XiniType.INT.optional(), layouts);
        touch();
    }

    /**
     * Uses what a script or the end of its run needs besides the values.
     *
     * @throws IllegalStateException if one of the results is wrong
     */
    private static void touch() {
        final ExecutionContext context = ExecutionContext.create();
        final long wrapped = Integers.add(context, IntegerType.of(IntegerKind.I8), OverflowPolicy.WRAP, 127L, 1L);
        final boolean trapped = XiniTrap.isTrapCode(Integers.divisionByZero(context).code());
        final boolean begun = new Handover(Duration.ofHours(1L)).begin();
        final boolean empty = CallOutcome.nothing() instanceof CallOutcome.Nothing;
        final boolean cancelled = Failures.cancelled(XiniPath.parse("a")).kind() == ScriptFailure.Kind.CANCELLED;
        final boolean written = Values.text(XiniType.DURATION, 1_000_000_000L).equals("1s");
        final StructuralText writer = new StructuralTexts().of(CheckType.listOf(CheckType.STRING), NO_TYPES);
        final boolean walked = writer.write(context, XiniList.ofCharged(context, List.of("a")), 8).equals("[\"a\"]");
        final boolean hosted = HostResult.none().kind() == HostResult.Kind.NONE
                && XiniConversion.convert(XiniValue.of(1), XiniType.LONG) instanceof XiniConversion.Converted;
        if (wrapped != -128L || !trapped || !begun || !empty || !cancelled || !written || !walked || !hosted
                || ScriptStats.none().steps() != 0L) {
            throw new IllegalStateException("the runtime does not work as it is built");
        }
    }

    /**
     * Converts a value to its run-time form and back.
     *
     * @param value value to convert
     * @param type its type
     * @param layouts layout of the struct
     * @throws IllegalStateException if another value comes back
     */
    private static void convert(@NotNull final XiniValue value, @NotNull final XiniType type,
                                @NotNull final VariantTypes layouts) {
        final XiniValue back = Values.toModel(ExecutionContext.create(), Values.fromModel(value, type, layouts), type,
                layouts);
        if (!value.equals(back)) {
            throw new IllegalStateException("a value of type " + type.name() + " changes by its conversion");
        }
    }
}
