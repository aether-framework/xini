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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * Finds the types that have no value.
 *
 * <p>These are {@code never}, an enum without variants, and every tuple, struct and variant that needs a value of such
 * a type. A match needs no arm for them. An optional value, a list, a map and a result always count as having values.
 *
 * <p>The instance is confined to the search that owns it and remembers its answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EmptyTypes {

    /**
     * One alternative of a declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Way {
        /**
         * The struct or enum.
         */
        @NotNull private final XiniSymbol.Item owner;
        /**
         * Whether a part of it is known to have no value.
         */
        private boolean lost;

        /**
         * Creates an alternative that can be built as far as is known.
         *
         * @param owner the struct or enum
         */
        private Way(@NotNull final XiniSymbol.Item owner) {
            this.owner = owner;
        }
    }

    /**
     * Declarations of the program.
     */
    @NotNull private final TypeTable types;
    /**
     * Receives the cost of every step in units.
     */
    @NotNull private final IntConsumer cost;
    /**
     * Declarations whose answer is known.
     */
    @NotNull private final Set<XiniSymbol.Item> known = new HashSet<>();
    /**
     * Known declarations without a value.
     */
    @NotNull private final Set<XiniSymbol.Item> empty = new HashSet<>();

    /**
     * Stores the declarations.
     *
     * @param types the declarations of the program
     * @param cost receives the cost of every step in units
     * @throws NullPointerException if an argument is {@code null}
     */
    EmptyTypes(@NotNull final TypeTable types, @NotNull final IntConsumer cost) {
        this.types = Objects.requireNonNull(types, "types");
        this.cost = Objects.requireNonNull(cost, "cost");
    }

    /**
     * Reports whether a type has no value.
     *
     * @param type the resolved type
     * @return {@code true} when no value exists
     */
    boolean isEmpty(@NotNull final CheckType type) {
        if (type.form() != CheckType.Form.TUPLE && !type.isDeclared()) {
            return type.form() == CheckType.Form.NEVER;
        }
        this.learn(type);
        return this.lacksValue(List.of(type));
    }

    /**
     * Finds the answers for every declaration a type reaches through its parts.
     *
     * <p>A declaration is empty when all its alternatives need an empty part. Every empty declaration is followed once
     * to the alternatives that need it, so the cost is linear in the size of the declarations. A type that only
     * contains itself is not found, because it is rejected elsewhere.
     *
     * @param root the type
     */
    private void learn(@NotNull final CheckType root) {
        final Map<XiniSymbol.Item, Integer> open = new HashMap<>();
        final Map<XiniSymbol.Item, List<Way>> users = new HashMap<>();
        final ArrayDeque<XiniSymbol.Item> lost = new ArrayDeque<>();
        final ArrayDeque<XiniSymbol.Item> found = new ArrayDeque<>();
        this.parts(List.of(root), new ArrayList<>()).forEach(found::push);
        while (!found.isEmpty()) {
            final XiniSymbol.Item declaration = found.pop();
            this.cost.accept(1);
            if (!this.known.add(declaration)) {
                continue;
            }
            final List<List<TypeTable.Field>> alternatives = this.alternatives(declaration);
            open.put(declaration, alternatives.size());
            if (alternatives.isEmpty()) {
                lost.push(declaration);
            }
            for (final List<TypeTable.Field> fields : alternatives) {
                this.cost.accept(1);
                final Way way = new Way(declaration);
                final List<CheckType> impossible = new ArrayList<>();
                for (final XiniSymbol.Item part : this.parts(fields.stream().map(TypeTable.Field::type).toList(),
                        impossible)) {
                    users.computeIfAbsent(part, _ -> new ArrayList<>()).add(way);
                    found.push(part);
                    if (this.empty.contains(part)) {
                        impossible.add(CheckType.NEVER);
                    }
                }
                if (!impossible.isEmpty()) {
                    lose(way, open, lost);
                }
            }
        }
        while (!lost.isEmpty()) {
            final XiniSymbol.Item declaration = lost.pop();
            this.empty.add(declaration);
            for (final Way way : users.getOrDefault(declaration, List.of())) {
                this.cost.accept(1);
                lose(way, open, lost);
            }
        }
    }

    /**
     * Notes that one way to build a value needs a part without a value.
     *
     * @param way the way, which counts once
     * @param open the number of ways left for each declaration
     * @param lost receives the declaration when no way is left
     */
    private static void lose(@NotNull final Way way, @NotNull final Map<XiniSymbol.Item, Integer> open,
                             @NotNull final ArrayDeque<XiniSymbol.Item> lost) {
        if (!way.lost) {
            way.lost = true;
            if (open.merge(way.owner, -1, Integer::sum) == 0) {
                lost.push(way.owner);
            }
        }
    }

    /**
     * Lists the declarations that the parts of a value have directly or inside tuples.
     *
     * @param types the types of the parts
     * @param impossible receives the types {@code never} among them
     * @return the declarations, possibly repeated
     */
    @NotNull
    private List<XiniSymbol.Item> parts(@NotNull final List<CheckType> types,
                                        @NotNull final List<CheckType> impossible) {
        final List<XiniSymbol.Item> result = new ArrayList<>();
        final ArrayDeque<CheckType> pending = new ArrayDeque<>(types);
        while (!pending.isEmpty()) {
            final CheckType type = pending.pop();
            this.cost.accept(1);
            if (type.form() == CheckType.Form.NEVER) {
                impossible.add(type);
            } else if (type.form() == CheckType.Form.TUPLE) {
                type.arguments().forEach(pending::push);
            } else if (type.declaration() != null) {
                result.add(type.declaration());
            }
        }
        return result;
    }

    /**
     * Lists the ways to build a value of a declared type.
     *
     * @param declaration the struct or enum
     * @return the fields of each way; a single way without fields for an unknown declaration
     */
    @NotNull
    private List<List<TypeTable.Field>> alternatives(@NotNull final XiniSymbol.Item declaration) {
        final TypeTable.EnumType enumeration = this.types.enumType(declaration);
        if (enumeration != null) {
            return enumeration.variants().stream().map(TypeTable.Variant::fields).toList();
        }
        final TypeTable.StructType struct = this.types.struct(declaration);
        return List.of(struct == null ? List.of() : struct.fields());
    }

    /**
     * Reports whether one of several parts has no value, from the answers found so far.
     *
     * @param parts the types of the parts
     * @return {@code true} when a part is empty
     */
    private boolean lacksValue(@NotNull final List<CheckType> parts) {
        final ArrayDeque<CheckType> pending = new ArrayDeque<>(parts);
        while (!pending.isEmpty()) {
            final CheckType type = pending.pop();
            this.cost.accept(1);
            if (type.form() == CheckType.Form.NEVER
                    || (type.declaration() != null && this.empty.contains(type.declaration()))) {
                return true;
            }
            if (type.form() == CheckType.Form.TUPLE) {
                type.arguments().forEach(pending::push);
            }
        }
        return false;
    }
}
