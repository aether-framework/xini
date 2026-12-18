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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.value.SectionLookup;
import de.splatgames.aether.xini.runtime.value.SectionRef;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the four methods of a {@code Section} value against a lookup that answers from a fixed table: the paths
 * they ask for, their results and their exact steps and units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionCallsTest {

    @ParameterizedTest(name = "{0}({1})")
    @DisplayName("a call asks for the resolved path and costs its exact steps and units")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            Section.has      ~ a       ~ true                      ~ s.a ~ 2 ~ 0
            Section.has      ~ x       ~ false                     ~ s.x ~ 2 ~ 0
            Section.has      ~ t.a     ~ true                      ~ s.t.a ~ 4 ~ 0
            Section.has      ~ ``      ~ false                     ~ -   ~ 1 ~ 0
            Section.has      ~ a..b    ~ false                     ~ -   ~ 5 ~ 0
            Section.has      ~ .a      ~ false                     ~ -   ~ 3 ~ 0
            Section.get      ~ a       ~ Some(Int(5))              ~ s.a ~ 2 ~ 4
            Section.get      ~ l       ~ Some(List(Int(1),Int(2))) ~ s.l ~ 4 ~ 11
            Section.get      ~ x       ~ None                      ~ s.x ~ 2 ~ 0
            Section.get      ~ a..b    ~ None                      ~ -   ~ 5 ~ 0
            """)
    void chargesLookups(@NotNull final String name, @NotNull final String text, @NotNull final String result,
                        @NotNull final String asked, final long steps, final long units) {
        final Table table = new Table();
        final ExecutionContext context = context(steps, units);

        final Object value = call(name, table, text).execute(link(name, text, table), context);

        assertThat(show(value)).isEqualTo(result);
        assertThat(table.asked).isEqualTo(asked.equals("-") ? List.of() : List.of(asked));
        assertThat(context.stepsUsed()).isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).isEqualTo(units);
        if (steps > 1L) {
            // a limit of no steps cannot be set, and the first step of any run is charged anyway
            assertThatExceptionOfType(StepLimitExceeded.class)
                    .isThrownBy(() -> call(name, table, text).execute(link(name, text, table),
                            context(steps - 1L, units)));
        }
    }

    @Test
    @DisplayName("keys and sections list the names of the section and cost one step and one unit per name more")
    void chargesListings() {
        final Table table = new Table();
        final ExecutionContext keys = context(3L, 3L);
        final ExecutionContext sections = context(2L, 2L);

        final XiniList names = (XiniList) call("Section.keys", table, null).execute(
                link("Section.keys", null, table), keys);
        final XiniList subs = (XiniList) call("Section.sections", table, null).execute(
                link("Section.sections", null, table), sections);

        assertThat(names.asList()).containsExactly("a", "l");
        assertThat(subs.asList()).containsExactly("t");
        assertThat(table.asked).containsExactly("keys s", "sections s");
        assertThat(keys.stepsUsed()).isEqualTo(3L);
        assertThat(keys.allocationUnitsUsed()).isEqualTo(3L);
        assertThat(sections.stepsUsed()).isEqualTo(2L);
        assertThat(sections.allocationUnitsUsed()).isEqualTo(2L);
    }

    @Test
    @DisplayName("a path longer than a path may be is no key, not a failure")
    void refusesLongPaths() {
        final String text = String.join(".", Collections.nCopies(XiniPath.MAX_LENGTH, "a"));
        final Table table = new Table();

        assertThat(call("Section.has", table, text).execute(link("Section.has", text, table),
                ExecutionContext.create())).isEqualTo(false);
        assertThat(show(call("Section.get", table, text).execute(link("Section.get", text, table),
                ExecutionContext.create()))).isEqualTo("None");
        assertThat(table.asked).isEmpty();
    }

    @NotNull
    private static TestCall call(@NotNull final String name, @NotNull final Table table,
                                 @Nullable final String text) {
        final SectionRef receiver = new SectionRef(XiniPath.parse("s"), table);
        return text == null
                ? new TestCall(List.of(CheckType.SECTION), List.of(receiver), null, TestCall.MAX_LENGTH)
                : new TestCall(List.of(CheckType.SECTION, CheckType.STRING), List.of(receiver, text), null,
                TestCall.MAX_LENGTH);
    }

    @NotNull
    private static BuiltinCode link(@NotNull final String name, @Nullable final String text,
                                    @NotNull final Table table) {
        return Objects.requireNonNull(BuiltinTable.standard().find(name), name).link(call(name, table, text));
    }

    @NotNull
    private static String show(@NotNull final Object value) {
        return switch (value) {
            case final XiniVariant variant when variant.family() == XiniVariant.Family.OPTION ->
                    variant.isNone() ? "None" : "Some(" + show(variant.field(0)) + ")";
            case final XiniVariant variant -> variant.name() + "(" + show(variant.field(0)) + ")";
            case final XiniList list -> {
                final List<String> parts = new ArrayList<>();
                for (final Object element : list.asList()) {
                    parts.add(show(element));
                }
                yield String.join(",", parts);
            }
            default -> String.valueOf(value);
        };
    }

    @NotNull
    private static ExecutionContext context(final long steps, final long units) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(Math.max(1L, steps))
                .withMaxAllocationUnits(Math.max(1L, units))).build();
    }

    /**
     * A lookup of the section {@code s} with the keys {@code a} and {@code l} and the section {@code t}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Table implements SectionLookup {

        /**
         * What the calls asked for, in order.
         */
        private final List<String> asked = new ArrayList<>();

        /**
         * Lists the keys.
         *
         * @param context active evaluation context
         * @param section section path
         * @return the keys of {@code s}
         */
        @NotNull
        @Override
        public List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            this.asked.add("keys " + section);
            return List.of("a", "l");
        }

        /**
         * Lists the sections.
         *
         * @param context active evaluation context
         * @param section section path
         * @return the sections of {@code s}
         */
        @NotNull
        @Override
        public List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            this.asked.add("sections " + section);
            return List.of("t");
        }

        /**
         * Answers whether a key exists.
         *
         * @param context active evaluation context
         * @param path path
         * @return whether the path is {@code s.a}, {@code s.l} or {@code s.t.a}
         */
        @Override
        public boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            this.asked.add(path.toString());
            return List.of("s.a", "s.l", "s.t.a").contains(path.toString());
        }

        /**
         * Reads a key.
         *
         * @param context active evaluation context
         * @param path path
         * @return 5 for {@code s.a}, the list of 1 and 2 for {@code s.l}, otherwise nothing
         */
        @Nullable
        @Override
        public XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            this.asked.add(path.toString());
            return switch (path.toString()) {
                case "s.a" -> XiniValue.of(5);
                case "s.l" -> XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
                default -> null;
            };
        }
    }
}
