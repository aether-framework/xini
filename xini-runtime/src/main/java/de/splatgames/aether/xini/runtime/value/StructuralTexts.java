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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Makes the writers of structural texts for the types of one load, and the names of these types.
 *
 * <p>What is found about a type is kept, so a declared type is read once, however many calls write its values. A
 * declared type may contain itself through a list, a map or an optional.
 *
 * <h2>Thread safety</h2>
 * Not thread-safe. The {@link StructuralText} it returns is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see StructuralText
 */
@ApiStatus.Experimental
public final class StructuralTexts {

    /**
     * Parts of every type that was asked for so far, all of them complete.
     */
    @NotNull
    private final Map<CheckType, StructuralText.Shape> known = new HashMap<>();

    /**
     * Creates an empty collection for one load.
     */
    public StructuralTexts() {
    }

    /**
     * Returns the writer for the values of a type.
     *
     * @param type static type of the values
     * @param shapes declarations of the load, the same at every call
     * @return the writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the type is no type of a value or the load lacks a declaration
     */
    @NotNull
    public StructuralText of(@NotNull final CheckType type, @NotNull final ValueShapes shapes) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(shapes, "shapes");
        // an answer that fails leaves nothing unfinished behind
        final Map<CheckType, StructuralText.Shape> added = new HashMap<>();
        final Deque<StructuralText.Shape> open = new ArrayDeque<>();
        final StructuralText.Shape root = this.shape(type, shapes, added, open);
        while (!open.isEmpty()) {
            for (final StructuralText.Parts parts : open.pop().variants) {
                for (int index = 0; index < parts.types.size(); index++) {
                    parts.shapes[index] = this.shape(parts.types.get(index), shapes, added, open);
                }
            }
        }
        this.known.putAll(added);
        return new StructuralText(root);
    }

    /**
     * Returns the name of a type, with the module of every type that a file with a module declares.
     *
     * @param type any type
     * @param shapes declarations of the load
     * @return the name, such as {@code List<shop::Euro>}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String typeName(@NotNull final CheckType type, @NotNull final ValueShapes shapes) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(shapes, "shapes");
        return type.name(atom -> {
            final String name = Objects.requireNonNull(atom.atom(), "atom").name();
            final String module = shapes.moduleOf(atom);
            return module == null ? name : module + "::" + name;
        });
    }

    /**
     * Returns the shape of a type and queues a new one, whose parts are still missing.
     *
     * @param type static type
     * @param shapes declarations of the load
     * @param added shapes of this request
     * @param open shapes whose parts are missing
     * @return the shape
     */
    @NotNull
    private StructuralText.Shape shape(@NotNull final CheckType type, @NotNull final ValueShapes shapes,
                                       @NotNull final Map<CheckType, StructuralText.Shape> added,
                                       @NotNull final Deque<StructuralText.Shape> open) {
        final StructuralText.Shape finished = this.known.get(type);
        if (finished != null) {
            return finished;
        }
        final StructuralText.Shape begun = added.get(type);
        if (begun != null) {
            return begun;
        }
        final StructuralText.Shape created = create(type, shapes);
        added.put(type, created);
        open.push(created);
        return created;
    }

    /**
     * Creates the shape of a type without the shapes of its parts.
     *
     * @param type static type
     * @param shapes declarations of the load
     * @return the shape
     * @throws IllegalArgumentException if no value has the type
     */
    @NotNull
    private static StructuralText.Shape create(@NotNull final CheckType type, @NotNull final ValueShapes shapes) {
        final List<CheckType> arguments = type.arguments();
        return switch (type.form()) {
            case ATOM -> type.declaration() == null ? scalar(Objects.requireNonNull(type.atom(), "atom"))
                    : declared(type, shapes);
            case UNIT -> composite(StructuralText.VARIANT, List.of(tuple(List.of())));
            case TUPLE -> composite(StructuralText.VARIANT, List.of(tuple(arguments)));
            case SECTION -> new StructuralText.Shape(StructuralText.SECTION, null, "", List.of());
            case VALUE -> composite(StructuralText.VARIANT, values());
            case LIST -> composite(StructuralText.LIST, List.of(new StructuralText.Parts("[", List.of(), "]",
                    arguments)));
            case MAP -> composite(StructuralText.MAP, List.of(new StructuralText.Parts("[", List.of(), "]",
                    arguments)));
            case OPTIONAL -> composite(StructuralText.VARIANT, List.of(constant("None"), wrapper("Some",
                    arguments.getFirst())));
            case RESULT -> composite(StructuralText.VARIANT, List.of(wrapper("Ok", arguments.getFirst()),
                    wrapper("Err", arguments.getLast())));
            case FUNCTION, NEVER -> new StructuralText.Shape(StructuralText.FIXED, null, typeName(type, shapes),
                    List.of());
            case VARIABLE, ERROR -> throw new IllegalArgumentException("no value has the type " + type.name());
        };
    }

    /**
     * Creates the shape of a value without parts.
     *
     * @param type type of the value
     * @return the shape
     */
    @NotNull
    private static StructuralText.Shape scalar(@NotNull final XiniType type) {
        final boolean quoted = XiniType.STRING.equals(type) || XiniType.CHAR.equals(type);
        return new StructuralText.Shape(quoted ? StructuralText.QUOTED : StructuralText.SCALAR, type, "", List.of());
    }

    /**
     * Creates the shape of a struct or an enum.
     *
     * @param type declared type
     * @param shapes declarations of the load
     * @return the shape with one variant for a struct
     */
    @NotNull
    private static StructuralText.Shape declared(@NotNull final CheckType type, @NotNull final ValueShapes shapes) {
        final XiniSymbol.Item declaration = Objects.requireNonNull(type.declaration(), "declaration");
        final boolean choice = declaration.kind() == ItemKind.ENUM;
        final String owner = declaration.name().text();
        final List<StructuralText.Parts> variants = new ArrayList<>();
        for (final TypeTable.Variant variant : shapes.variants(declaration)) {
            final String name = choice ? owner + "::" + variant.name() : owner;
            final List<String> labels = new ArrayList<>();
            final List<CheckType> types = new ArrayList<>();
            final boolean named = !choice || variant.form() == TypeTable.Form.STRUCT;
            for (final TypeTable.Field field : variant.fields()) {
                final String separator = types.isEmpty() ? "" : ", ";
                labels.add(named ? separator + field.name() + ": " : separator);
                types.add(field.type());
            }
            if (named) {
                variants.add(types.isEmpty() ? constant(name + " {}")
                        : new StructuralText.Parts(name + " { ", labels, " }", types));
            } else {
                variants.add(variant.form() == TypeTable.Form.UNIT ? constant(name)
                        : new StructuralText.Parts(name + "(", labels, ")", types));
            }
        }
        return composite(StructuralText.VARIANT, variants);
    }

    /**
     * Creates the variants of the type {@code Value}, in the order of their tags.
     *
     * @return the variants, each with one part
     */
    @NotNull
    private static List<StructuralText.Parts> values() {
        final List<StructuralText.Parts> variants = new ArrayList<>();
        for (final ValueVariant variant : ValueVariant.values()) {
            variants.add(wrapper("Value::" + variant.text(), variant.payload()));
        }
        return variants;
    }

    /**
     * Creates the parts of a tuple.
     *
     * @param types types of the elements
     * @return parts between parentheses
     */
    @NotNull
    private static StructuralText.Parts tuple(@NotNull final List<CheckType> types) {
        final List<String> labels = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            labels.add(index == 0 ? "" : ", ");
        }
        return new StructuralText.Parts("(", labels, ")", types);
    }

    /**
     * Creates the parts of a variant that holds one value.
     *
     * @param name name of the variant
     * @param type type of the value
     * @return the one part between parentheses
     */
    @NotNull
    private static StructuralText.Parts wrapper(@NotNull final String name, @NotNull final CheckType type) {
        return new StructuralText.Parts(name + "(", List.of(""), ")", List.of(type));
    }

    /**
     * Creates a variant without parts.
     *
     * @param text the whole text
     * @return a variant that is only its text
     */
    @NotNull
    private static StructuralText.Parts constant(@NotNull final String text) {
        return new StructuralText.Parts(text, List.of(), "", List.of());
    }

    /**
     * Creates the shape of a value with parts.
     *
     * @param kind kind of the value
     * @param variants its variants by tag, or one
     * @return the shape
     */
    @NotNull
    private static StructuralText.Shape composite(final int kind, @NotNull final List<StructuralText.Parts> variants) {
        return new StructuralText.Shape(kind, null, "", variants);
    }
}
