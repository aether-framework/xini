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

package de.splatgames.aether.xini.model.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Preserves a type annotation exactly enough to resolve its written names later.
 *
 * <p>Unlike {@link XiniType}, aliases are not canonicalized: {@code i32} and {@code int} remain distinct references.
 * Qualified names carry their module spelling, generic arguments retain source order and up to two optional markers
 * are retained so that a later checker can diagnose a repeated marker.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=typeAnnotation :
 * final TypeRef annotation = TypeRef.mapOf(TypeRef.named("string"),
 *         TypeRef.qualified("app.base", "Ticks").optional());
 * return annotation.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits and thread safety</h2>
 * References nest at most {@value #MAX_DEPTH} levels and their canonical text contains at most
 * {@value #MAX_TEXT_LENGTH} UTF-16 units. Construction reads cached child depths and counts text before allocating
 * the canonical text. Instances and returned argument lists are immutable and thread-safe; equality is linear in the
 * canonical text and does not recursively traverse the reference tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeResolver
 */
@ApiStatus.Experimental
public final class TypeRef {

    /**
     * The maximum generic nesting depth, equal to
     * {@link de.splatgames.aether.xini.syntax.SyntaxLimits#MAX_NESTING_CEILING}.
     */
    public static final int MAX_DEPTH = XiniType.MAX_DEPTH;

    /**
     * The maximum canonical annotation text length.
     */
    public static final int MAX_TEXT_LENGTH = 1_000_000;

    /**
     * Identifies the grammar form of a type annotation.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * A qualified or unqualified name.
         */
        NAME,
        /**
         * A one-argument list annotation.
         */
        LIST,
        /**
         * A two-argument map annotation.
         */
        MAP
    }

    /**
     * Annotation grammar form.
     */
    @NotNull
    private final Form form;
    /**
     * Optional module qualifier.
     */
    @Nullable
    private final String module;
    /**
     * Written base name.
     */
    @NotNull
    private final String name;
    /**
     * Generic arguments in source order.
     */
    @NotNull
    private final @Unmodifiable List<TypeRef> arguments;
    /**
     * Number of retained optional markers.
     */
    private final int optionalMarks;
    /**
     * Cached generic nesting depth.
     */
    private final int depth;
    /**
     * Unambiguous canonical source text.
     */
    @NotNull
    private final String text;
    /**
     * Length of the canonical source text, bounded before concatenation.
     */
    private final int textLength;

    /**
     * Stores checked annotation state and builds its unambiguous text.
     *
     * @param form annotation form
     * @param module optional module qualifier
     * @param name written base name
     * @param arguments generic arguments
     * @param optionalMarks optional marker count from zero through two
     * @param depth cached nesting depth
     */
    private TypeRef(@NotNull final Form form, @Nullable final String module, @NotNull final String name,
                    @NotNull final List<TypeRef> arguments, final int optionalMarks, final int depth) {
        this.form = form;
        this.module = module;
        this.name = name;
        this.arguments = arguments;
        this.optionalMarks = optionalMarks;
        this.depth = depth;
        this.textLength = textLength(form, module, name, arguments, optionalMarks);
        final StringBuilder result = new StringBuilder(this.textLength);
        if (form == Form.NAME) {
            if (module != null) {
                result.append(module).append("::");
            }
            result.append(name);
        } else if (form == Form.LIST) {
            result.append("List<").append(arguments.getFirst().text).append('>');
        } else {
            result.append("Map<").append(arguments.get(0).text).append(", ").append(arguments.get(1).text).append('>');
        }
        result.append("?".repeat(optionalMarks));
        this.text = result.toString();
    }

    /**
     * Creates an unqualified written name without resolving it.
     *
     * @param name the non-empty written name
     * @return a new name reference
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty, malformed scalar text, contains type punctuation or
     *                                  exceeds {@value #MAX_TEXT_LENGTH} UTF-16 units
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static TypeRef named(@NotNull final String name) {
        checkPart(name, "name");
        return new TypeRef(Form.NAME, null, name, List.of(), 0, 0);
    }

    /**
     * Creates a module-qualified written name without resolving it.
     *
     * @param module the non-empty module spelling
     * @param name the non-empty written name
     * @return a new qualified name reference
     * @throws NullPointerException if {@code module} or {@code name} is {@code null}
     * @throws IllegalArgumentException if either part is empty, malformed scalar text, contains type punctuation or
     *                                  their combined canonical text exceeds {@value #MAX_TEXT_LENGTH} UTF-16 units
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static TypeRef qualified(@NotNull final String module, @NotNull final String name) {
        checkPart(module, "module");
        checkPart(name, "name");
        return new TypeRef(Form.NAME, module, name, List.of(), 0, 0);
    }

    /**
     * Creates a list annotation around one element reference.
     *
     * @param element the written element type
     * @return a new list reference
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws IllegalArgumentException if the result exceeds {@value #MAX_DEPTH} nesting levels or
     *                                  {@value #MAX_TEXT_LENGTH} UTF-16 units
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static TypeRef listOf(@NotNull final TypeRef element) {
        Objects.requireNonNull(element, "element");
        final int depth = element.depth + 1;
        checkDepth(depth);
        return new TypeRef(Form.LIST, null, "List", List.of(element), 0, depth);
    }

    /**
     * Creates a map annotation retaining both the written key and value references.
     *
     * @param key the written key type
     * @param value the written value type
     * @return a new map reference
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the result exceeds {@value #MAX_DEPTH} nesting levels or
     *                                  {@value #MAX_TEXT_LENGTH} UTF-16 units
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static TypeRef mapOf(@NotNull final TypeRef key, @NotNull final TypeRef value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        final int depth = Math.max(key.depth, value.depth) + 1;
        checkDepth(depth);
        return new TypeRef(Form.MAP, null, "Map", List.of(key, value), 0, depth);
    }

    /**
     * Adds one optional marker, retaining at most two markers.
     *
     * @return a new reference until two marks are present, then this instance
     * @throws IllegalArgumentException if the result exceeds {@value #MAX_TEXT_LENGTH} UTF-16 units
     */
    @NotNull
    @Contract(pure = true)
    public TypeRef optional() {
        if (this.optionalMarks == 2) {
            return this;
        }
        return new TypeRef(this.form, this.module, this.name, this.arguments, this.optionalMarks + 1, this.depth);
    }

    /**
     * Returns the annotation grammar form.
     *
     * @return the name, list or map form
     */
    @NotNull
    @Contract(pure = true)
    public Form form() {
        return this.form;
    }

    /**
     * Returns the module spelling of a qualified name.
     *
     * @return the module spelling, or {@code null} for every unqualified or generic form
     */
    @Nullable
    @Contract(pure = true)
    public String module() {
        return this.module;
    }

    /**
     * Returns the written name, or {@code List} or {@code Map} for a generic form.
     *
     * @return the retained base name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns generic arguments in source order.
     *
     * @return an immutable list, empty for a name
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TypeRef> arguments() {
        return this.arguments;
    }

    /**
     * Returns the retained optional marker count.
     *
     * @return zero, one or two
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2) int optionalMarks() {
        return this.optionalMarks;
    }

    /**
     * Reports whether at least one optional marker was written.
     *
     * @return {@code true} when {@link #optionalMarks()} is positive
     */
    @Contract(pure = true)
    public boolean isOptional() {
        return this.optionalMarks > 0;
    }

    /**
     * Returns the greatest generic nesting depth, with a name at depth zero.
     *
     * @return a value from zero through {@value #MAX_DEPTH}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_DEPTH) int depth() {
        return this.depth;
    }

    /**
     * Compares the unambiguous canonical source text.
     *
     * @param other the value to compare
     * @return {@code true} for an annotation with identical retained spelling
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof TypeRef reference && this.text.equals(reference.text));
    }

    /**
     * Returns the JDK-specified hash of the canonical text.
     *
     * @return the text hash
     */
    @Override
    public int hashCode() {
        return this.text.hashCode();
    }

    /**
     * Returns the unambiguous canonical source form.
     *
     * @return the retained type annotation text
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }

    /**
     * Validates one name or module part without deciding whether it resolves.
     *
     * @param text the part to inspect
     * @param what the parameter name used in failures
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the part is empty or contains a forbidden character
     */
    private static void checkPart(@NotNull final String text, @NotNull final String what) {
        Objects.requireNonNull(text, what);
        if (text.isEmpty()) {
            throw new IllegalArgumentException(what + " is empty");
        }
        int index = 0;
        while (index < text.length()) {
            final char unit = text.charAt(index);
            final int codePoint = text.codePointAt(index);
            if (Character.isSurrogate(unit) && Character.charCount(codePoint) == 1) {
                throw new IllegalArgumentException(what + " contains an unpaired surrogate at offset " + index);
            }
            final int category = Character.getType(codePoint);
            if (codePoint == '<' || codePoint == '>' || codePoint == ',' || codePoint == '?' || codePoint == ':'
                    || codePoint == ' ' || codePoint == '\t' || category == Character.CONTROL
                    || category == Character.FORMAT || category == Character.LINE_SEPARATOR
                    || category == Character.PARAGRAPH_SEPARATOR) {
                final String digits = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
                throw new IllegalArgumentException(what + " contains the character U+" + "0".repeat(Math.max(0,
                        4 - digits.length())) + digits + ", which a type name cannot hold");
            }
            index += Character.charCount(codePoint);
        }
    }

    /**
     * Calculates and bounds the canonical text before allocating its builder.
     *
     * @param form annotation form
     * @param module optional module qualifier
     * @param name base name
     * @param arguments generic arguments
     * @param optionalMarks optional marker count
     * @return the checked text length
     * @throws IllegalArgumentException if the canonical text exceeds the length limit
     */
    private static int textLength(@NotNull final Form form, @Nullable final String module, @NotNull final String name,
                                  @NotNull final List<TypeRef> arguments, final int optionalMarks) {
        final long length = switch (form) {
            case NAME -> (module == null ? 0L : (long) module.length() + 2L) + name.length();
            case LIST -> 6L + arguments.getFirst().textLength;
            case MAP -> 7L + arguments.get(0).textLength + arguments.get(1).textLength;
        } + optionalMarks;
        if (length > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("a type annotation text is at most 1000000 UTF-16 units");
        }
        return (int) length;
    }

    /**
     * Rejects a generic nesting depth beyond the syntax ceiling.
     *
     * @param depth the candidate depth
     * @throws IllegalArgumentException if the candidate exceeds the nesting limit
     */
    private static void checkDepth(final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("a type annotation nests at most 512 levels");
        }
    }
}
