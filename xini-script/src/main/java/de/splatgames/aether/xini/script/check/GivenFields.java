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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Compares the fields that a struct literal or a struct pattern writes with the declared ones.
 *
 * <p>One mistake gets one report: a field that does not exist is not reported as a missing field as well. Its help
 * names the fields that are missing besides.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class GivenFields {

    /**
     * Number of declared fields that cost one budget step.
     */
    private static final int FIELDS_PER_STEP = 64;

    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Name of the struct or path of the variant, for reports.
     */
    @NotNull private final String owner;
    /**
     * Declared fields, or {@code null} when they are unknown and nothing is reported.
     */
    @Nullable private final List<TypeTable.Field> declared;
    /**
     * Positions of the declared fields by name.
     */
    @NotNull private final Map<String, Integer> positions = new HashMap<>();
    /**
     * Names that no report offers: all that the source writes, and those that a report offered already.
     */
    @NotNull private final Set<String> taken = new HashSet<>();
    /**
     * Positions of the fields that were given.
     */
    @NotNull private final BitSet given = new BitSet();
    /**
     * Whether a field was malformed or unknown, so that a missing field can be the same mistake.
     */
    private boolean unclear;

    /**
     * Whether every declared field has to be given.
     */
    private final boolean required;
    /**
     * Number of written names that are no declared field.
     */
    private int strangers;

    /**
     * Starts the fields of one literal or pattern.
     *
     * @param reports report sink
     * @param budget the budget that pays for the declared fields
     * @param owner name of the struct or path of the variant
     * @param declared the declared fields, or {@code null} when they are unknown
     * @param written the normalised names of all fields that the source gives
     * @param required whether every declared field has to be given
     * @throws NullPointerException if an argument other than {@code declared} is {@code null}
     */
    GivenFields(@NotNull final CheckReports reports, @NotNull final Budget budget, @NotNull final String owner,
                @Nullable final List<TypeTable.Field> declared, @NotNull final List<String> written,
                final boolean required) {
        this.required = required;
        this.reports = Objects.requireNonNull(reports, "reports");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.declared = declared;
        this.taken.addAll(Objects.requireNonNull(written, "written"));
        if (declared != null) {
            Objects.requireNonNull(budget, "budget").step(declared.size() / FIELDS_PER_STEP);
            for (int index = 0; index < declared.size(); index++) {
                this.positions.put(declared.get(index).name(), index);
            }
            this.strangers = (int) written.stream().filter(name -> !this.positions.containsKey(name)).count();
        }
    }

    /**
     * Finds the position of a declared field.
     *
     * @param name the normalised name, or {@code null} for malformed syntax
     * @return the declaration index, or {@code null} if there is no such field
     */
    @Nullable
    Integer position(@Nullable final String name) {
        return name == null ? null : this.positions.get(name);
    }

    /**
     * Reports whether a field was given before.
     *
     * @param position the declaration index
     * @return {@code true} if an earlier field has the position
     */
    boolean isGiven(final int position) {
        return this.given.get(position);
    }

    /**
     * Passes a field that the parser reported; its name still counts as given.
     *
     * @param name the normalised name, or {@code null} for a field without one
     */
    void skip(@Nullable final String name) {
        final Integer position = this.position(name);
        if (position == null) {
            this.unclear = true;
        } else {
            this.given.set(position);
        }
    }

    /**
     * Counts a field as given and reports one that does not exist or that was given before.
     *
     * @param span the span of the name
     * @param name the normalised name
     * @param repair writes the field with the right name for a help, or {@code null} if no other name would be correct
     * @return whether the field exists and is given for the first time
     */
    boolean give(@NotNull final Span span, @NotNull final String name, @Nullable final UnaryOperator<String> repair) {
        final Integer position = this.position(name);
        if (position == null) {
            this.unclear = true;
            if (this.declared != null) {
                this.reports.structField(span, this.owner, "has no", name,
                        this.reports.showsHelp() ? this.help(span, name, repair) : null);
            }
            return false;
        }
        if (this.given.get(position)) {
            this.reports.structField(span, this.owner, "repeats", name, null);
            return false;
        }
        this.given.set(position);
        return true;
    }

    /**
     * Reports the fields that a struct literal without a base, or a struct pattern without {@code ..}, leaves out.
     *
     * @param span the span of the name of the struct
     * @param fix writes the missing fields, or {@code null} where no change is offered
     * @return whether no field is missing; {@code true} as well if a report about a field covers it
     */
    boolean complete(@NotNull final Span span, @Nullable final Function<List<TypeTable.Field>, Suggestion> fix) {
        final List<String> missing = this.unclear ? List.of() : this.free();
        if (missing.isEmpty()) {
            return true;
        }
        final Suggestion change = fix == null || this.declared == null || !this.reports.showsHelp() ? null
                : fix.apply(this.declared.stream().filter(field -> missing.contains(field.name())).toList());
        this.reports.structField(span, this.owner, "needs", missing.getFirst(),
                Repair.of(missing.size() == 1 ? null
                        : CheckReports.bounded("missing: `" + String.join("`, `", missing) + "`"), change));
        return false;
    }

    /**
     * Writes the help of a report about an unknown field.
     *
     * @param span the span of the name
     * @param name the normalised name
     * @param repair writes the field with the right name, or {@code null} if no other name would be correct
     * @return the field that was meant with its change and the fields that are missing besides, or {@code null} for
     *         neither
     */
    @Nullable
    private Repair help(@NotNull final Span span, @NotNull final String name,
                        @Nullable final UnaryOperator<String> repair) {
        final Repair near = repair == null ? null : this.near(span, name, repair);
        // with several unknown names a later one can still mean one of the fields that are missing now
        final List<String> missing = !this.required || this.strangers > 1 ? List.of()
                : this.free().stream().filter(field -> !this.taken.contains(field)).toList();
        if (missing.isEmpty()) {
            return near;
        }
        final String list = "missing: `" + String.join("`, `", missing) + "`";
        return near == null ? new Repair(CheckReports.bounded(list))
                : new Repair(CheckReports.bounded(near.help() + " " + list), near.fixes());
    }

    /**
     * Finds the declared field that an unknown name most likely means, without offering it.
     *
     * @param name the normalised name
     * @return the field, or {@code null}
     */
    @Nullable
    String meant(@NotNull final String name) {
        return this.position(name) != null ? null : NearNames.closest(name, this.free().stream()
                .filter(field -> !this.taken.contains(field)).toList());
    }

    /**
     * Finds the declared field that an unknown name most likely means.
     *
     * @param span the span of the name
     * @param name the normalised name
     * @param repair writes the field with the right name
     * @return the help and the change, or {@code null}
     */
    @Nullable
    private Repair near(@NotNull final Span span, @NotNull final String name,
                        @NotNull final UnaryOperator<String> repair) {
        final List<String> found = NearNames.nearest(name, this.free().stream()
                .filter(field -> !this.taken.contains(field)).toList());
        if (!found.isEmpty()) {
            this.taken.add(found.getFirst());
        }
        return NearNames.repair(span, found.stream().map(repair).toList());
    }

    /**
     * Lists the declared fields that were not given yet.
     *
     * @return the names in declaration order
     */
    @NotNull
    private List<String> free() {
        final List<String> names = new ArrayList<>();
        if (this.declared != null) {
            for (int index = this.given.nextClearBit(0); index < this.declared.size();
                 index = this.given.nextClearBit(index + 1)) {
                names.add(this.declared.get(index).name());
            }
        }
        return names;
    }
}
