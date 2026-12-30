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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.XiniSection;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Configures record binding without changing the configuration state.
 *
 * <p>Defaults use {@link MethodHandles#publicLookup()}, relaxed component names, errors for unknown keys, and no
 * custom codecs. A key or child section that no record component binds is the error {@code XINI5053}, so a misspelt
 * key fails binding instead of being passed over; {@link #ignoreUnknownKeys()} and {@link #warnUnknownKeys()} relax
 * this where a section holds keys for someone else. Withers create immutable copies, and the last of
 * {@link #strict()}, {@link #warnUnknownKeys()} and {@link #ignoreUnknownKeys()} determines unknown-key handling.
 * Codec lookup boxes primitive classes and matches an exact class without subtype search. A record codec from
 * {@link XiniCodecs#recordOf(Class)} that binds a component uses the unknown-key handling of these options.
 *
 * <p>Binding and the loader's schema have separate defaults on purpose: a schema allows keys it does not declare
 * ({@code UnknownKeys.ALLOW}), because it checks a whole file shared by many readers, while binding treats an unbound
 * key as an error, because a record states everything its section should hold.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=bindLookup :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
 * final LocalServer server = config.section("server")
 *         .bind(LocalServer.class, MethodHandles.lookup());
 * return server.port();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe when their codecs are thread-safe. Equality compares lookup and codec
 * instances by identity because neither has a structural application contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.XiniSection#bind(Class, BindOptions)
 */
public final class BindOptions {

    /**
     * Maximum distinct exact codec registrations.
     */
    private static final int MAX_CODECS = 1_024;

    /**
     * Shared default options.
     */
    @NotNull
    private static final BindOptions DEFAULTS = new BindOptions(
            MethodHandles.publicLookup(), true, false, Unknown.ERROR, Map.of());

    /**
     * Constructor and accessor lookup for record classes.
     */
    @NotNull
    private final MethodHandles.Lookup lookup;

    /**
     * Whether snake-case and kebab-case candidates are considered.
     */
    private final boolean relaxedNames;

    /**
     * Whether enum constants match ignoring case and with {@code -} equal to {@code _}.
     *
     * @since 0.2.0
     */
    private final boolean relaxedEnums;

    /**
     * Unknown-key policy.
     */
    @NotNull
    private final Unknown unknown;

    /**
     * Exact boxed class-to-codec registrations in insertion order.
     */
    @NotNull
    private final Map<Class<?>, XiniCodec<?>> codecs;

    /**
     * Stores one immutable option set.
     *
     * @param lookup record access lookup
     * @param relaxedNames relaxed-name flag
     * @param relaxedEnums relaxed enum matching flag
     * @param unknown unknown-key policy
     * @param codecs exact codec registrations
     */
    private BindOptions(@NotNull final MethodHandles.Lookup lookup, final boolean relaxedNames,
                        final boolean relaxedEnums, @NotNull final Unknown unknown,
                        @NotNull final Map<Class<?>, XiniCodec<?>> codecs) {
        this.lookup = lookup;
        this.relaxedNames = relaxedNames;
        this.relaxedEnums = relaxedEnums;
        this.unknown = unknown;
        this.codecs = Collections.unmodifiableMap(new LinkedHashMap<>(codecs));
    }

    /**
     * Returns the shared default option set.
     *
     * @return public lookup, relaxed names, unknown-key errors, and no codecs
     */
    @NotNull
    @Contract(pure = true)
    public static BindOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy that treats unknown direct keys and child sections as errors.
     *
     * <p>Since 0.2.0 this is the default, so the call only undoes an earlier {@link #warnUnknownKeys()} or
     * {@link #ignoreUnknownKeys()}.
     *
     * @return a new strict option set
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BindOptions strict() {
        return new BindOptions(this.lookup, this.relaxedNames, this.relaxedEnums, Unknown.ERROR, this.codecs);
    }

    /**
     * Returns a copy that reports unknown direct keys and child sections as warnings instead of errors.
     *
     * <p>A warning does not stop binding: {@code tryBind} returns the record together with the {@code XINI5053}
     * warnings, and the throwing {@code bind} returns the record and drops them. Use it where extra keys are expected
     * and should stay visible to a caller that reads the result.
     *
     * @return a new warning option set
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BindOptions warnUnknownKeys() {
        return new BindOptions(this.lookup, this.relaxedNames, this.relaxedEnums, Unknown.WARN, this.codecs);
    }

    /**
     * Returns a copy that omits diagnostics for unknown direct keys and child sections.
     *
     * @return a new ignoring option set
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BindOptions ignoreUnknownKeys() {
        return new BindOptions(this.lookup, this.relaxedNames, this.relaxedEnums, Unknown.IGNORE, this.codecs);
    }

    /**
     * Returns a copy using the supplied lookup for record constructors and component accessors.
     *
     * @param lookup lookup with the caller-selected access privileges
     * @return a new option set
     * @throws NullPointerException if {@code lookup} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public BindOptions withLookup(@NotNull final MethodHandles.Lookup lookup) {
        return new BindOptions(Objects.requireNonNull(lookup, "lookup"), this.relaxedNames, this.relaxedEnums,
                this.unknown, this.codecs);
    }

    /**
     * Returns a copy that matches only the declared Java component name.
     *
     * @return a new exact-name option set
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BindOptions exactNames() {
        return new BindOptions(this.lookup, false, this.relaxedEnums, this.unknown, this.codecs);
    }

    /**
     * Returns a copy that matches enum constants as {@code lenient().getEnum} does: ignoring the case of ASCII letters,
     * treating {@code -} and {@code _} as equal, and ignoring spaces and tabs at the ends.
     *
     * <p>{@code very-fast}, {@code Very_Fast} and {@code VERY_FAST} all bind the constant {@code VERY_FAST};
     * {@code veryfast} does not. The rule applies to enum components, to enums inside {@code Optional}, and to enum
     * list elements and map values, nested ones included. A text that matches two constants is {@code XINI5007}
     * naming both. Without this option the exact constant name is required, and the help of {@code XINI5007} names
     * {@code relaxedEnums()}. An explicit codec for the enum class is not affected.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=bindRelaxedEnums :
     * final XiniConfig config = Xini.parse("#xini 1\n[game]\nmode = very-fast\n");
     * final Game game = config.section("game")
     *         .bind(Game.class, BindOptions.defaults().relaxedEnums());
     * return game.mode();
     * }
     * <!-- @formatter:on -->
     *
     * @return a new option set with relaxed enum matching
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public BindOptions relaxedEnums() {
        return new BindOptions(this.lookup, this.relaxedNames, true, this.unknown, this.codecs);
    }

    /**
     * Returns a copy with an exact codec registration for the boxed class.
     *
     * <p>A later registration for the same class replaces it without changing insertion order. A registration replaces
     * a component whose effective class is exactly {@code type}, including {@code Optional<T>} after unwrapping.
     * Built-in scalar list elements and map values retain their standard conversions, and record map values retain
     * section binding, even when their element or value class has a registration; only a codec made by
     * {@link XiniCodecs#quantityOf(String, Class)} reads a record map value as a value. A collection needing a custom
     * scalar conversion therefore belongs in an application wrapper with a codec for that wrapper. Registrations for
     * generic container classes and facade view types are refused because their shape is resolved by binding itself.
     *
     * @param <T> codec value type
     * @param type exact application class, boxed when primitive
     * @param codec codec for that class
     * @return a new option set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the class is unsupported for registration or a new registration would exceed
     *                                  1,024 registrations
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public <T> BindOptions withCodec(@NotNull final Class<T> type, @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        final Class<?> boxed = box(type);
        if (boxed == java.util.Optional.class || boxed == java.util.List.class || boxed == java.util.Map.class
                || boxed == Object.class || boxed == XiniSection.class || boxed == XiniNode.class
                || boxed == Void.class || boxed == void.class) {
            throw new IllegalArgumentException("a codec cannot be registered for " + boxed.getName());
        }
        if (!this.codecs.containsKey(boxed) && this.codecs.size() == MAX_CODECS) {
            throw new IllegalArgumentException("at most " + MAX_CODECS + " codecs may be registered");
        }
        final LinkedHashMap<Class<?>, XiniCodec<?>> copy = new LinkedHashMap<>(this.codecs);
        copy.put(boxed, codec);
        return new BindOptions(this.lookup, this.relaxedNames, this.relaxedEnums, this.unknown, copy);
    }

    /**
     * Returns a copy that binds an application record from quantities of one named type.
     *
     * <p>This is exactly {@code withCodec(recordType, XiniCodecs.quantityOf(typeName, recordType))}: the record
     * class is read through {@link XiniCodecs#quantityOf(String, Class)} wherever binding meets it, as a component,
     * inside {@code Optional}, as a list element and as a map value, and it replaces a registration of the same
     * class, including one that a loader made with
     * {@link de.splatgames.aether.xini.load.XiniLoader.Builder#quantity(String, Class)}.
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param recordType record class with exactly one integral component, reachable with the public lookup
     * @return a new option set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@link XiniCodecs#quantityOf(String, Class)} refuses the pair, or a new
     *                                  registration would exceed 1,024 registrations
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public <T extends Record> BindOptions withQuantity(@NotNull final String typeName,
                                                       @NotNull final Class<T> recordType) {
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(recordType, "recordType");
        return this.withCodec(recordType, XiniCodecs.quantityOf(typeName, recordType));
    }

    /**
     * Returns the lookup used for record access.
     *
     * @return caller-selected lookup
     */
    @NotNull
    @Contract(pure = true)
    public MethodHandles.Lookup lookup() {
        return this.lookup;
    }

    /**
     * Reports whether snake-case and kebab-case candidates are considered.
     *
     * @return relaxed-name flag
     */
    @Contract(pure = true)
    public boolean relaxedNames() {
        return this.relaxedNames;
    }

    /**
     * Reports whether enum constants match with the relaxed rule of {@link #relaxedEnums()}.
     *
     * @return {@code true} after {@link #relaxedEnums()}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean relaxesEnums() {
        return this.relaxedEnums;
    }

    /**
     * Reports whether unknown keys are binding errors.
     *
     * @return {@code true} for the defaults and after the effective last {@link #strict()} call
     */
    @Contract(pure = true)
    public boolean isStrict() {
        return this.unknown == Unknown.ERROR;
    }

    /**
     * Reports whether unknown keys are binding warnings.
     *
     * @return {@code true} after the effective last {@link #warnUnknownKeys()} call
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean warnsUnknownKeys() {
        return this.unknown == Unknown.WARN;
    }

    /**
     * Reports whether unknown keys are omitted from diagnostics.
     *
     * @return {@code true} after the effective last {@link #ignoreUnknownKeys()} call
     */
    @Contract(pure = true)
    public boolean ignoresUnknownKeys() {
        return this.unknown == Unknown.IGNORE;
    }

    /**
     * Finds the codec registered for one exact boxed class.
     *
     * @param <T> codec value type
     * @param type exact class, boxed when primitive
     * @return registered codec, or {@code null}; no subtype search is performed
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked")
    @Contract(pure = true)
    public <T> XiniCodec<T> codec(@NotNull final Class<T> type) {
        Objects.requireNonNull(type, "type");
        return (XiniCodec<T>) this.codecs.get(box(type));
    }

    /**
     * Compares flags by value and lookup and codec instances by identity.
     *
     * @param other candidate option set
     * @return whether all option semantics are equal
     */
    @Override
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final BindOptions that) || this.lookup != that.lookup
                || this.relaxedNames != that.relaxedNames || this.relaxedEnums != that.relaxedEnums
                || this.unknown != that.unknown
                || this.codecs.size() != that.codecs.size()) {
            return false;
        }
        for (final Map.Entry<Class<?>, XiniCodec<?>> entry : this.codecs.entrySet()) {
            if (that.codecs.get(entry.getKey()) != entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes flags and the identities used by equality.
     *
     * @return identity-aware hash
     */
    @Override
    public int hashCode() {
        int hash = 31 * System.identityHashCode(this.lookup) + Boolean.hashCode(this.relaxedNames);
        hash = 31 * hash + Boolean.hashCode(this.relaxedEnums);
        hash = 31 * hash + this.unknown.text.hashCode();
        int codecHash = 0;
        for (final Map.Entry<Class<?>, XiniCodec<?>> entry : this.codecs.entrySet()) {
            codecHash += System.identityHashCode(entry.getKey()) ^ System.identityHashCode(entry.getValue());
        }
        return 31 * hash + codecHash;
    }

    /**
     * Returns a bounded value-free option summary.
     *
     * @return lookup, name policy, enum policy, unknown-key policy and registered class names
     */
    @NotNull
    @Override
    public String toString() {
        final String lookupName = this.lookup == MethodHandles.publicLookup()
                ? "public" : this.lookup.lookupClass().getName();
        final StringBuilder classes = new StringBuilder("[");
        for (final Class<?> type : this.codecs.keySet()) {
            if (classes.length() > 1) {
                classes.append(", ");
            }
            classes.append(type.getName());
        }
        classes.append(']');
        return "BindOptions[lookup=" + lookupName + ", names=" + (this.relaxedNames ? "relaxed" : "exact")
                + ", enums=" + (this.relaxedEnums ? "relaxed" : "exact")
                + ", unknownKeys=" + this.unknown.text + ", codecs=" + classes + ']';
    }

    /**
     * Boxes primitive classes for exact registration lookup.
     *
     * @param type class to normalize
     * @return wrapper class or the unchanged class
     */
    @NotNull
    private static Class<?> box(@NotNull final Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type;
    }

    /**
     * Names the three unknown-key policies.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Unknown {
        /**
         * Reports unknown keys as warnings.
         */
        WARN("warn"),
        /**
         * Reports unknown keys as errors.
         */
        ERROR("error"),
        /**
         * Omits unknown-key diagnostics.
         */
        IGNORE("ignore");

        /**
         * Stable text used by the option summary.
         */
        @NotNull
        private final String text;

        /**
         * Stores the summary text.
         *
         * @param text summary text
         */
        Unknown(@NotNull final String text) {
            this.text = text;
        }
    }
}
