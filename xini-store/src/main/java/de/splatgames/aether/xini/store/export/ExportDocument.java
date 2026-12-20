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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The prepared content of an export, handed to an {@link ExportSink}.
 *
 * <p>All policy decisions are made before a document exists: which keys are written, which are masked, which values
 * are the in-memory ones, in which order. A sink only lays the document out. The document also precomputes what
 * every sink would otherwise have to derive: the sections that carry keys or a written header, and the quantity types
 * in use together with the names they are written under.
 *
 * <h2>Quantity names</h2>
 * Two files may declare different quantity types of one name. {@link #quantityTypes()} lists the distinct types in the
 * order of their first use. The first type of a name keeps it; each later, different type of the same name takes the
 * smallest number {@code n >= 2} for which {@code name + n} is neither already assigned nor the original name of
 * any listed type, so {@code Ticks} and a different {@code Ticks} become {@code Ticks} and {@code Ticks2}.
 *
 * <p>{@link #toString()} counts entries and sections and prints no value.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportSink
 */
@ApiStatus.Experimental
public final class ExportDocument {

    /**
     * The built-in types that a type of a file can hide, in alphabetical order.
     */
    @NotNull
    private static final @Unmodifiable List<String> HIDING = List.of("List", "Map", "Result", "Section", "Value");

    /**
     * The minor version from which on a file may declare a type of such a name.
     */
    private static final int HIDING_SINCE = 1;

    /**
     * Number of walk steps between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * The options of the export.
     */
    @NotNull
    private final XiniExport options;

    /**
     * The entries in output order.
     */
    @NotNull
    private final List<ExportEntry> entries;

    /**
     * The sections in output order.
     */
    @NotNull
    private final List<XiniPath> sections;

    /**
     * The distinct quantity types in order of first use, each with its written name.
     */
    @NotNull
    private final Map<XiniType, String> quantityNames;

    /**
     * The distinct quantity types in order of first use.
     */
    @NotNull
    private final List<XiniType> quantityTypes;

    /**
     * Whether some entry holds a script text.
     */
    private final boolean script;

    /**
     * Whether some entry holds the text of a script that runs when the document is loaded.
     */
    private final boolean runs;

    /**
     * The minor version of the language that the document needs.
     */
    private final int versionMinor;

    /**
     * Creates one document.
     *
     * @param options the options of the export
     * @param entries the entries in output order
     * @param sections the sections in output order
     * @param quantityNames the quantity types with their written names, in order of first use
     * @param script whether some entry holds a script text
     * @param runs whether the text of a script that runs when the document is loaded is among them
     * @param versionMinor the minor version of the language that the document needs
     */
    private ExportDocument(@NotNull final XiniExport options, @NotNull final List<ExportEntry> entries,
                           @NotNull final List<XiniPath> sections, @NotNull final Map<XiniType, String> quantityNames,
                           final boolean script, final boolean runs, final int versionMinor) {
        this.options = options;
        this.entries = entries;
        this.sections = sections;
        this.quantityNames = quantityNames;
        this.quantityTypes = List.copyOf(quantityNames.keySet());
        this.script = script;
        this.runs = runs;
        this.versionMinor = versionMinor;
    }

    /**
     * Prepares a document.
     *
     * <p>The sections are those with a direct entry in entry order, followed by the written headers that carry no
     * entry; under {@link XiniExport.Order#SORTED} they are sorted by path. The walk over types and values is
     * iterative and polls the cancellation every 1,024 steps.
     *
     * @param options the options of the export
     * @param entries the entries in output order
     * @param headerSections the paths of the section headers that are written, in declaration order
     * @param scriptTypes the quantity types that the script texts of the entries name; they are declared in the
     *         document like those of the keys, after them
     * @param cancellation the cancellation token
     * @return the document
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static ExportDocument create(@NotNull final XiniExport options, @NotNull final List<ExportEntry> entries,
                                 @NotNull final List<XiniPath> headerSections,
                                 @NotNull final List<XiniType> scriptTypes,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(scriptTypes, "scriptTypes");
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(headerSections, "headerSections");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<ExportEntry> copy = List.copyOf(entries);
        final Steps steps = new Steps(cancellation);
        final Set<XiniPath> sectionSet = new LinkedHashSet<>();
        boolean script = false;
        boolean runs = false;
        int versionMinor = 0;
        final Set<XiniType> used = new LinkedHashSet<>();
        for (final ExportEntry entry : copy) {
            steps.step();
            if (entry.path().length() >= 2) {
                sectionSet.add(entry.path().parent());
            }
            if (entry.content() instanceof ExportContent.Source) {
                script = true;
                runs |= entry.origin().file().scriptMode() == ScriptMode.ALLOW;
                versionMinor = Math.max(versionMinor, entry.origin().file().versionMinor());
            }
            if (entry.type() != null) {
                collectTypes(entry.type(), used, steps);
            }
            if (entry.content() instanceof final ExportContent.Value value) {
                collectValueTypes(value.value(), used, steps);
            }
        }
        for (final XiniType type : scriptTypes) {
            steps.step();
            used.add(type.nonOptional());
        }
        for (final XiniPath header : headerSections) {
            steps.step();
            if (!header.isRoot()) {
                sectionSet.add(header);
            }
        }
        final List<XiniPath> sections = new ArrayList<>(sectionSet);
        if (options.order() == XiniExport.Order.SORTED) {
            sections.sort(XiniPath::compareTo);
        }
        final Map<XiniType, String> names = name(used);
        if (!Collections.disjoint(names.values(), HIDING)) {
            versionMinor = Math.max(versionMinor, HIDING_SINCE);
        }
        return new ExportDocument(options, copy, List.copyOf(sections), names, script, runs, versionMinor);
    }

    /**
     * Adds the quantity types that occur in one type, element and value types included.
     *
     * @param root the type to walk
     * @param used the destination, in order of first use
     * @param steps the cancellation counter
     */
    private static void collectTypes(@NotNull final XiniType root, @NotNull final Set<XiniType> used,
                                     @NotNull final Steps steps) {
        XiniType current = root.nonOptional();
        while (true) {
            steps.step();
            final XiniValueKind kind = current.kind();
            if (kind == XiniValueKind.QUANTITY) {
                used.add(current);
                return;
            }
            final XiniType next = kind == XiniValueKind.LIST ? current.elementType()
                    : kind == XiniValueKind.MAP ? current.valueType() : null;
            if (next == null) {
                return;
            }
            current = next.nonOptional();
        }
    }

    /**
     * Adds the quantity types of all quantities inside one value.
     *
     * @param root the value to walk
     * @param used the destination, in order of first use
     * @param steps the cancellation counter
     */
    private static void collectValueTypes(@NotNull final XiniValue root, @NotNull final Set<XiniType> used,
                                          @NotNull final Steps steps) {
        final Deque<XiniValue> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            steps.step();
            final XiniValue value = pending.pop();
            if (value instanceof final XiniValue.Quantity quantity) {
                used.add(quantity.value().type().nonOptional());
            } else if (value instanceof final XiniValue.ListValue list) {
                final List<XiniValue> elements = list.elements();
                for (int index = elements.size() - 1; index >= 0; index--) {
                    pending.push(elements.get(index));
                }
            } else if (value instanceof final XiniValue.MapValue map) {
                final List<XiniValue> values = new ArrayList<>(map.entries().values());
                for (int index = values.size() - 1; index >= 0; index--) {
                    pending.push(values.get(index));
                }
            }
        }
    }

    /**
     * Assigns written names to the used quantity types.
     *
     * @param used the distinct types in order of first use
     * @return the types with their written names, in the same order
     */
    @NotNull
    private static Map<XiniType, String> name(@NotNull final Set<XiniType> used) {
        final Set<String> originals = new HashSet<>();
        for (final XiniType type : used) {
            originals.add(type.name());
        }
        final Set<String> assigned = new HashSet<>();
        final Map<XiniType, String> names = new LinkedHashMap<>();
        for (final XiniType type : used) {
            String candidate = type.name();
            if (assigned.contains(candidate)) {
                int number = 2;
                while (assigned.contains(type.name() + number) || originals.contains(type.name() + number)) {
                    number++;
                }
                candidate = type.name() + number;
            }
            assigned.add(candidate);
            names.put(type, candidate);
        }
        return Collections.unmodifiableMap(names);
    }

    /**
     * Returns the options this document was prepared with.
     *
     * @return the options
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport options() {
        return this.options;
    }

    /**
     * Returns the keys to write.
     *
     * @return the entries in output order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ExportEntry> entries() {
        return this.entries;
    }

    /**
     * Returns the non-root sections that carry a key or a written header.
     *
     * @return the section paths in first-appearance order, or sorted under {@link XiniExport.Order#SORTED}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> sections() {
        return this.sections;
    }

    /**
     * Returns the distinct quantity types in use.
     *
     * @return the non-optional types of all quantities that occur in written values and types, in order of first use
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniType> quantityTypes() {
        return this.quantityTypes;
    }

    /**
     * Returns the name under which a quantity type is written.
     *
     * @param type a quantity type of {@link #quantityTypes()}, optional or not
     * @return the written name
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is not in {@link #quantityTypes()}
     */
    @NotNull
    @Contract(pure = true)
    public String quantityName(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        final String name = this.quantityNames.get(type.nonOptional());
        if (name == null) {
            throw new IllegalArgumentException("the type is not a quantity type of this document");
        }
        return name;
    }

    /**
     * Reports whether some entry is the text of a script that runs when the document is loaded.
     *
     * <p>The text of a script that the file of its key shows without running it is not counted: a document that holds
     * only such texts is written so that it runs nothing.
     *
     * @return {@code true} when an entry has {@link ExportContent.Source} content and the file of its key lets the
     *         script run
     */
    @Contract(pure = true)
    public boolean runsScript() {
        return this.runs;
    }

    /**
     * Reports whether some entry is the text of a script.
     *
     * @return {@code true} when an entry has {@link ExportContent.Source} content
     */
    @Contract(pure = true)
    public boolean hasScript() {
        return this.script;
    }

    /**
     * Reports whether the document declares a unit type under a name.
     *
     * @param name the name of a type
     * @return whether the name is the written name of a type of {@link #quantityTypes()}
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @Contract(pure = true)
    boolean declares(@NotNull final String name) {
        return this.quantityNames.containsValue(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the names of built-in types that the unit types of the document hide.
     *
     * @return the names, in alphabetical order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<String> hiddenNames() {
        return HIDING.stream().filter(this::declares).toList();
    }

    /**
     * Returns the minor version of the language that the document needs.
     *
     * <p>A script may use what the version of its file brings, so the document needs the highest version among the
     * files of its scripts. A unit type named like a type of the prelude, as {@code List}, needs {@code 1.1}. All other
     * keys and values need no newer version than {@code 1.0}.
     *
     * @return the minor version of the written header
     * @since 0.2.0
     */
    @Contract(pure = true)
    public int versionMinor() {
        return this.versionMinor;
    }

    /**
     * Describes the document by its sizes.
     *
     * @return the entry and section counts, never a value
     */
    @NotNull
    @Override
    public String toString() {
        return "ExportDocument[" + this.entries.size() + " entries, " + this.sections.size() + " sections]";
    }

    /**
     * Counts walk steps and checks the cancellation at a bounded interval.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Steps {

        /**
         * The cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Steps since the last check.
         */
        private int count;

        /**
         * Creates a counter.
         *
         * @param cancellation the cancellation token
         */
        private Steps(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Counts one step and checks the cancellation when the interval is full.
         *
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void step() {
            this.count++;
            if (this.count >= CANCELLATION_INTERVAL) {
                this.count = 0;
                this.cancellation.checkCancelled();
            }
        }
    }
}
