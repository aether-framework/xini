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

package de.splatgames.aether.xini.schema;

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.internal.quantity.QuantityTyped;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Declares one typed configuration key, its absence policy and ordered value constraints.
 *
 * <p>Paths are relative to the section on which a key is used. Instances are immutable and thread-safe when their
 * codec, defaults and predicates are thread-safe. Constraint evaluation invokes predicates in declaration order until
 * the first rejection, so its cost is linear in the declared rules plus application predicate work. A key intentionally
 * retains identity equality because predicates have no useful structural equality.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=schemaKeys :
 * enum Level { DEBUG, INFO, WARN }
 * final XiniKey<Integer> port = XiniKey.ofInt("server.port")
 *         .withDefault(8080)
 *         .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
 * final XiniKey<String> host = XiniKey.ofString("server.host").withDefault("0.0.0.0");
 * final XiniKey<Level> logLevel = XiniKey.ofEnum("log.level", Level.class).withDefault(Level.INFO);
 * return XiniSchema.of(port, host, logLevel);
 * }
 * <!-- @formatter:on -->
 *
 * @param <T> decoded Java value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniKey<T> {

    /**
     * Maximum accepted constraint or key description length in UTF-16 code units.
     */
    private static final int MAX_DESCRIPTION_LENGTH = 1_000;

    /**
     * Relative key path.
     */
    @NotNull
    private final XiniPath path;

    /**
     * Codec used to decode the key.
     */
    @NotNull
    private final XiniCodec<T> codec;

    /**
     * Application default used when the key is absent, or {@code null}.
     */
    @Nullable
    private final T defaultValue;

    /**
     * Whether absence without a default is accepted by validation.
     */
    private final boolean optional;

    /**
     * Ordered immutable value constraints.
     */
    @NotNull
    private final List<Rule<T>> rules;

    /**
     * Human-readable key description, or {@code null}.
     */
    @Nullable
    private final String description;

    /**
     * XINI type name suitable for a template, or {@code null}.
     */
    @Nullable
    private final String typeName;

    /**
     * Additional template hint, or {@code null}.
     */
    @Nullable
    private final String hint;

    /**
     * Stores one immutable declaration.
     *
     * @param path relative key path
     * @param codec value codec
     * @param defaultValue application default, or {@code null}
     * @param optional whether absence is accepted
     * @param rules ordered constraints
     * @param description key description, or {@code null}
     * @param typeName template type, or {@code null}
     * @param hint template hint, or {@code null}
     */
    private XiniKey(@NotNull final XiniPath path, @NotNull final XiniCodec<T> codec,
                    @Nullable final T defaultValue, final boolean optional,
                    @NotNull final List<Rule<T>> rules, @Nullable final String description,
                    @Nullable final String typeName, @Nullable final String hint) {
        this.path = path;
        this.codec = codec;
        this.defaultValue = defaultValue;
        this.optional = optional;
        this.rules = List.copyOf(rules);
        this.description = description;
        this.typeName = typeName;
        this.hint = hint;
    }

    /**
     * Declares a string key.
     *
     * @param path non-empty relative path
     * @return a required string key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<String> ofString(@NotNull final String path) {
        return create(path, XiniCodecs.STRING, "string", null);
    }

    /**
     * Declares a boolean key.
     *
     * @param path non-empty relative path
     * @return a required boolean key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Boolean> ofBoolean(@NotNull final String path) {
        return create(path, XiniCodecs.BOOLEAN, "boolean", null);
    }

    /**
     * Declares a 32-bit integer key.
     *
     * @param path non-empty relative path
     * @return a required integer key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Integer> ofInt(@NotNull final String path) {
        return create(path, XiniCodecs.INT, "int", null);
    }

    /**
     * Declares a 64-bit integer key.
     *
     * @param path non-empty relative path
     * @return a required long key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Long> ofLong(@NotNull final String path) {
        return create(path, XiniCodecs.LONG, "long", null);
    }

    /**
     * Declares a binary32 floating-point key.
     *
     * @param path non-empty relative path
     * @return a required float key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Float> ofFloat(@NotNull final String path) {
        return create(path, XiniCodecs.FLOAT, "float", null);
    }

    /**
     * Declares a binary64 floating-point key.
     *
     * @param path non-empty relative path
     * @return a required double key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Double> ofDouble(@NotNull final String path) {
        return create(path, XiniCodecs.DOUBLE, "double", null);
    }

    /**
     * Declares an unbounded integer key.
     *
     * @param path non-empty relative path
     * @return a required big-integer key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<BigInteger> ofBigInt(@NotNull final String path) {
        return create(path, XiniCodecs.BIGINT, "bigint", null);
    }

    /**
     * Declares an arbitrary-precision decimal key.
     *
     * @param path non-empty relative path
     * @return a required decimal key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<BigDecimal> ofDecimal(@NotNull final String path) {
        return create(path, XiniCodecs.DECIMAL, "decimal", null);
    }

    /**
     * Declares a duration key.
     *
     * @param path non-empty relative path
     * @return a required duration key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Duration> ofDuration(@NotNull final String path) {
        return create(path, XiniCodecs.DURATION, "duration", null);
    }

    /**
     * Declares a byte-size key represented as a count of bytes.
     *
     * @param path non-empty relative path
     * @return a required size key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<Long> ofSize(@NotNull final String path) {
        return create(path, XiniCodecs.SIZE, "size", null);
    }

    /**
     * Declares a local-date key.
     *
     * @param path non-empty relative path
     * @return a required date key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<LocalDate> ofDate(@NotNull final String path) {
        return create(path, XiniCodecs.DATE, "date", null);
    }

    /**
     * Declares a local-time key.
     *
     * @param path non-empty relative path
     * @return a required time key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<LocalTime> ofTime(@NotNull final String path) {
        return create(path, XiniCodecs.TIME, "time", null);
    }

    /**
     * Declares a local date-time key.
     *
     * @param path non-empty relative path
     * @return a required date-time key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<LocalDateTime> ofDateTime(@NotNull final String path) {
        return create(path, XiniCodecs.DATETIME, "datetime", null);
    }

    /**
     * Declares an offset date-time key.
     *
     * @param path non-empty relative path
     * @return a required offset date-time key
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static XiniKey<OffsetDateTime> ofOffsetDateTime(@NotNull final String path) {
        return create(path, XiniCodecs.OFFSET_DATETIME, "offsetdatetime", null);
    }

    /**
     * Declares a key of the quantity type that files declare under a name.
     *
     * <p>The key reads a {@link XiniQuantity} as {@link de.splatgames.aether.xini.bind.XiniCodecs#quantity(String)}
     * does. A schema with the key requires the key in the file to be declared with a quantity type of that name;
     * any other type, an untyped text such as {@code 40t} included, is {@code XINI5061}. The type is matched by its
     * declared name alone, without a module qualifier, not by its declaration: units and base type are not compared. A
     * default must be a quantity of a type of that name. {@link XiniSchema#toTemplate()} writes the key with its type
     * annotation and, when it has a default, the {@code unit} declaration of the default's type before the first
     * section. For a registered record use {@code of(path, XiniCodecs.quantityOf(typeName, recordType))}.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityKey :
     * final XiniKey<XiniQuantity> respawn = XiniKey.ofQuantity("respawn", "Ticks");
     * final XiniConfig config = Xini.loader()
     *         .schema(XiniSchema.of(respawn))
     *         .load(XiniSource.text("wave.xini", """
     *                 #xini 1
     *                 unit Ticks: long { t = 1, sec = 20t }
     *                 respawn: Ticks = 3sec
     *                 """));
     * config.set(respawn, config.get(respawn).withCount(100));
     * return List.of(config.get(respawn).count(), config.get(respawn).toString());
     * }
     * <!-- @formatter:on -->
     *
     * @param path non-empty relative path
     * @param typeName name of the quantity type, without a module qualifier
     * @return a required quantity key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code typeName} cannot name a quantity type, or {@code path} is malformed
     *                                  or empty
     */
    @NotNull
    public static XiniKey<XiniQuantity> ofQuantity(@NotNull final String path, @NotNull final String typeName) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(typeName, "typeName");
        return create(path, XiniCodecs.quantity(typeName), typeName, null);
    }

    /**
     * Declares an exact-name enum key.
     *
     * @param <E> enum type
     * @param path non-empty relative path
     * @param type exact enum class
     * @return a required enum key carrying a bounded constants hint
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty, or the class is not an enum
     */
    @NotNull
    public static <E extends Enum<E>> XiniKey<E> ofEnum(@NotNull final String path,
                                                        @NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        return create(path, XiniCodecs.enumOf(type), null, enumHint(type));
    }

    /**
     * Declares a list key decoded element by element.
     *
     * @param <T> element type
     * @param path non-empty relative path
     * @param element element codec
     * @return a required list key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static <T> XiniKey<List<T>> ofList(@NotNull final String path,
                                              @NotNull final XiniCodec<T> element) {
        Objects.requireNonNull(element, "element");
        final XiniType elementType = builtInType(element);
        final String name = elementType == null ? null : XiniType.listOf(elementType).name();
        return create(path, XiniCodecs.listOf(element), name, null);
    }

    /**
     * Declares a key decoded by an application or built-in codec.
     *
     * @param <T> value type
     * @param path non-empty relative path
     * @param codec value codec
     * @return a required key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or empty
     */
    @NotNull
    public static <T> XiniKey<T> of(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(codec, "codec");
        final XiniType type = builtInType(codec);
        final String name = type != null ? type.name()
                : codec instanceof final QuantityTyped quantity ? quantity.quantityTypeName() : null;
        return create(path, codec, name, null);
    }

    /**
     * Returns a copy that uses the supplied application default when the key is absent.
     *
     * @param value non-null default value
     * @return a new key with the default
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value violates an existing constraint, or if the key was made by
     *                                  {@link #ofQuantity(String, String)} and the value is a quantity of a type of
     *                                  another name
     * @throws RuntimeException if an application predicate throws
     */
    @NotNull
    public XiniKey<T> withDefault(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final String quantity = this.quantityName();
        if (quantity != null && value instanceof final XiniQuantity given && !given.type().name().equals(quantity)) {
            throw new IllegalArgumentException("the default of `" + this.path + "` must be a quantity of type `"
                    + quantity + "`, not of type `" + given.type().name() + '`');
        }
        final String failed = this.violation(value);
        if (failed != null) {
            throw invalidDefault(failed);
        }
        return new XiniKey<>(this.path, this.codec, value, this.optional, this.rules,
                this.description, this.typeName, this.hint);
    }

    /**
     * Returns a copy on which absence does not produce a required-key diagnostic.
     *
     * @return this key when already optional, otherwise a new optional key
     */
    @NotNull
    public XiniKey<T> optional() {
        return this.optional ? this : new XiniKey<>(this.path, this.codec, this.defaultValue, true,
                this.rules, this.description, this.typeName, this.hint);
    }

    /**
     * Returns a copy with one constraint appended after all existing constraints.
     *
     * @param rule predicate that accepts valid values
     * @param description text completing the phrase {@code must ...}
     * @return a new key with the appended constraint
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the description is invalid or the current default fails the rule
     * @throws RuntimeException if the application predicate throws while checking a current default
     */
    @NotNull
    public XiniKey<T> check(@NotNull final Predicate<? super T> rule,
                            @NotNull final String description) {
        Objects.requireNonNull(rule, "rule");
        validateDescription(description);
        if (this.defaultValue != null && !rule.test(this.defaultValue)) {
            throw invalidDefault(description);
        }
        final List<Rule<T>> appended = new ArrayList<>(this.rules);
        appended.add(new Rule<>(rule, description));
        return new XiniKey<>(this.path, this.codec, this.defaultValue, this.optional, appended,
                this.description, this.typeName, this.hint);
    }

    /**
     * Returns a copy with a human-readable key description.
     *
     * @param description non-blank safe description
     * @return a new key carrying the description
     * @throws NullPointerException if {@code description} is {@code null}
     * @throws IllegalArgumentException if the description is blank, too long or contains a control
     */
    @NotNull
    public XiniKey<T> describedAs(@NotNull final String description) {
        validateDescription(description);
        return new XiniKey<>(this.path, this.codec, this.defaultValue, this.optional, this.rules,
                description, this.typeName, this.hint);
    }

    /**
     * Returns the relative key path.
     *
     * @return immutable non-empty path
     */
    @NotNull
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the codec used for values at this key.
     *
     * @return configured codec
     */
    @NotNull
    public XiniCodec<T> codec() {
        return this.codec;
    }

    /**
     * Returns the application default.
     *
     * @return default value, or {@code null} when none is configured
     */
    @Nullable
    public T defaultValue() {
        return this.defaultValue;
    }

    /**
     * Reports whether validation requires the key to be present.
     *
     * @return {@code true} exactly when the key has neither a default nor the optional flag
     */
    public boolean isRequired() {
        return this.defaultValue == null && !this.optional;
    }

    /**
     * Returns the human-readable key description.
     *
     * @return description, or {@code null} when none is configured
     */
    @Nullable
    public String description() {
        return this.description;
    }

    /**
     * Runs constraints in declaration order and returns the first failed description.
     *
     * @param value non-null value to check
     * @return first violated rule description, or {@code null} when every rule accepts the value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws RuntimeException if an application predicate throws
     */
    @Nullable
    public String violation(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        for (final Rule<T> rule : this.rules) {
            if (!rule.test().test(value)) {
                return rule.description();
            }
        }
        return null;
    }

    /**
     * Returns a bounded declaration summary without a default value or predicate.
     *
     * @return stable content-free summary
     */
    @NotNull
    @Override
    public String toString() {
        final String absence = this.defaultValue != null ? "default" : this.optional ? "optional" : "required";
        return "XiniKey[" + this.path + ": " + (this.typeName == null ? "codec" : this.typeName)
                + ", " + absence + ']';
    }

    /**
     * Returns a copy whose path is resolved below a prefix.
     *
     * @param prefix non-null path prefix
     * @return a new key with the resolved path
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if the resolved path exceeds the model limit
     */
    @NotNull
    XiniKey<T> rebased(@NotNull final XiniPath prefix) {
        Objects.requireNonNull(prefix, "prefix");
        return new XiniKey<>(prefix.resolve(this.path), this.codec, this.defaultValue, this.optional,
                this.rules, this.description, this.typeName, this.hint);
    }

    /**
     * Returns the template type name.
     *
     * @return XINI type name, or {@code null} for an opaque codec
     */
    @Nullable
    String typeName() {
        return this.typeName;
    }

    /**
     * Returns the quantity type name of a key made by {@link #ofQuantity(String, String)}.
     *
     * <p>Built-in, list and enum keys carry no name a quantity type can have, so the template name tells them apart.
     *
     * @return quantity type name, or {@code null} for any other key
     */
    @Nullable
    String quantityName() {
        return this.typeName != null && QuantityDeclaration.isValidName(this.typeName) ? this.typeName : null;
    }

    /**
     * Returns the additional template hint.
     *
     * @return hint, or {@code null}
     */
    @Nullable
    String hint() {
        return this.hint;
    }

    /**
     * Copies the ordered constraint descriptions for template generation.
     *
     * @return immutable descriptions in evaluation order
     */
    @NotNull
    @Unmodifiable
    List<String> ruleDescriptions() {
        final List<String> result = new ArrayList<>(this.rules.size());
        for (final Rule<T> rule : this.rules) {
            result.add(rule.description());
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether this declaration carries the optional flag.
     *
     * @return optional flag, independently of any default
     */
    boolean isOptional() {
        return this.optional;
    }

    /**
     * Creates a validated initial key.
     *
     * @param <T> value type
     * @param path textual path
     * @param codec value codec
     * @param typeName template type, or {@code null}
     * @param hint template hint, or {@code null}
     * @return a required immutable key
     * @throws NullPointerException if {@code path} or {@code codec} is {@code null}
     * @throws IllegalArgumentException if {@code path} is empty or malformed
     */
    @NotNull
    private static <T> XiniKey<T> create(@NotNull final String path, @NotNull final XiniCodec<T> codec,
                                         @Nullable final String typeName, @Nullable final String hint) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(codec, "codec");
        final XiniPath parsed = XiniPath.parse(path);
        if (parsed.isRoot()) {
            throw new IllegalArgumentException("a key needs a non-empty path");
        }
        return new XiniKey<>(parsed, codec, null, false, List.of(), null, typeName, hint);
    }

    /**
     * Maps a recognized scalar codec identity to its model type.
     *
     * @param codec candidate codec
     * @return scalar type, or {@code null} for another codec
     */
    @SuppressWarnings("ReferenceEquality")
    @Nullable
    private static XiniType builtInType(@NotNull final XiniCodec<?> codec) {
        if (codec == XiniCodecs.STRING) {
            return XiniType.STRING;
        }
        if (codec == XiniCodecs.BOOLEAN) {
            return XiniType.BOOLEAN;
        }
        if (codec == XiniCodecs.INT) {
            return XiniType.INT;
        }
        if (codec == XiniCodecs.LONG) {
            return XiniType.LONG;
        }
        if (codec == XiniCodecs.FLOAT) {
            return XiniType.FLOAT;
        }
        if (codec == XiniCodecs.DOUBLE) {
            return XiniType.DOUBLE;
        }
        if (codec == XiniCodecs.BIGINT) {
            return XiniType.BIGINT;
        }
        if (codec == XiniCodecs.DECIMAL) {
            return XiniType.DECIMAL;
        }
        if (codec == XiniCodecs.DURATION) {
            return XiniType.DURATION;
        }
        if (codec == XiniCodecs.SIZE) {
            return XiniType.SIZE;
        }
        if (codec == XiniCodecs.DATE) {
            return XiniType.DATE;
        }
        if (codec == XiniCodecs.TIME) {
            return XiniType.TIME;
        }
        if (codec == XiniCodecs.DATETIME) {
            return XiniType.DATETIME;
        }
        return codec == XiniCodecs.OFFSET_DATETIME ? XiniType.OFFSET_DATETIME : null;
    }

    /**
     * Builds the bounded list of enum constants shown in templates.
     *
     * @param <E> enum type
     * @param type exact enum class
     * @return bounded constants hint
     */
    @NotNull
    private static <E extends Enum<E>> String enumHint(@NotNull final Class<E> type) {
        final E[] constants = Objects.requireNonNull(type.getEnumConstants(), "enum constants");
        if (constants.length == 0) {
            return "an enum without constants";
        }
        final int shown = Math.min(constants.length, 32);
        final StringBuilder result = new StringBuilder("one of ");
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(constants[index].name());
        }
        if (shown < constants.length) {
            result.append(", ...");
        }
        return result.toString();
    }

    /**
     * Validates user-facing descriptive text.
     *
     * @param description candidate text
     * @throws NullPointerException if {@code description} is {@code null}
     * @throws IllegalArgumentException if it is blank, too long or contains a disallowed control
     */
    private static void validateDescription(@NotNull final String description) {
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            throw new IllegalArgumentException("description must not be blank");
        }
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("description must not exceed 1000 UTF-16 code units");
        }
        for (int index = 0; index < description.length(); index++) {
            final char current = description.charAt(index);
            if (Character.getType(current) == Character.CONTROL || current == 0x2028 || current == 0x2029) {
                throw new IllegalArgumentException("description must not contain control characters");
            }
        }
    }

    /**
     * Creates the fixed, value-free invalid-default exception.
     *
     * @param rule failed rule description
     * @return a new exception
     */
    @NotNull
    private IllegalArgumentException invalidDefault(@NotNull final String rule) {
        return new IllegalArgumentException("the default of `" + this.path + "` must " + rule);
    }

    /**
     * Stores one predicate with its user-facing description.
     *
     * @param <T> checked value type
     * @param test predicate invoked during validation
     * @param description text completing {@code must ...}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Rule<T>(@NotNull Predicate<? super T> test, @NotNull String description) {
    }
}
