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

import de.splatgames.aether.xini.internal.bridge.NodeAccess;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Provides immutable built-in codecs for XINI scalar and composite shapes.
 *
 * <p>Scalar constants use the same conversion and diagnostics as the corresponding typed getter. Composite factories
 * retain their child codec and preserve source or caller iteration order. Built-in codecs decode only
 * {@link XiniNode} instances supplied by XINI; this keeps source locations, secret masking and nested binding intact.
 *
 * <p>Every returned codec is immutable and thread-safe if the codec supplied to a composite factory is thread-safe.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=bindCodec :
 * final XiniCodec<PortRange> rangeCodec = XiniCodec.of(
 *         section -> new PortRange(section.getInt("first"), section.getInt("last")),
 *         (range, out) -> out.set("first", range.first()).set("last", range.last()));
 * final BindOptions options = BindOptions.defaults().withCodec(PortRange.class, rangeCodec);
 * final XiniConfig config = Xini.parse("#xini 1\n[server.range]\nfirst = 9000\nlast = 9002\n");
 * final RangeServer server = config.section("server").bind(RangeServer.class, options);
 * return server.range();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniCodecs {

    /**
     * String codec matching {@code getString}.
     */
    @NotNull
    public static final XiniCodec<String> STRING = scalar(String.class, false, "STRING");
    /**
     * Boolean codec matching {@code getBoolean}.
     */
    @NotNull
    public static final XiniCodec<Boolean> BOOLEAN = scalar(Boolean.class, false, "BOOLEAN");
    /**
     * Integer codec matching {@code getInt}.
     */
    @NotNull
    public static final XiniCodec<Integer> INT = scalar(Integer.class, false, "INT");
    /**
     * Long codec matching {@code getLong}.
     */
    @NotNull
    public static final XiniCodec<Long> LONG = scalar(Long.class, false, "LONG");
    /**
     * Binary32 codec matching {@code getFloat}.
     */
    @NotNull
    public static final XiniCodec<Float> FLOAT = scalar(Float.class, false, "FLOAT");
    /**
     * Binary64 codec matching {@code getDouble}.
     */
    @NotNull
    public static final XiniCodec<Double> DOUBLE = scalar(Double.class, false, "DOUBLE");
    /**
     * Unbounded integer codec matching {@code getBigInt}.
     */
    @NotNull
    public static final XiniCodec<BigInteger> BIGINT = scalar(BigInteger.class, false, "BIGINT");
    /**
     * Arbitrary-precision decimal codec matching {@code getDecimal}.
     */
    @NotNull
    public static final XiniCodec<BigDecimal> DECIMAL = scalar(BigDecimal.class, false, "DECIMAL");
    /**
     * Duration codec matching {@code getDuration}.
     */
    @NotNull
    public static final XiniCodec<Duration> DURATION = scalar(Duration.class, false, "DURATION");
    /**
     * Byte-size codec matching {@code getSize}.
     */
    @NotNull
    public static final XiniCodec<Long> SIZE = scalar(Long.class, true, "SIZE");
    /**
     * Local-date codec matching {@code getDate}.
     */
    @NotNull
    public static final XiniCodec<LocalDate> DATE = scalar(LocalDate.class, false, "DATE");
    /**
     * Local-time codec matching {@code getTime}.
     */
    @NotNull
    public static final XiniCodec<LocalTime> TIME = scalar(LocalTime.class, false, "TIME");
    /**
     * Local date-time codec matching {@code getDateTime}.
     */
    @NotNull
    public static final XiniCodec<LocalDateTime> DATETIME = scalar(LocalDateTime.class, false, "DATETIME");
    /**
     * Offset date-time codec matching {@code getOffsetDateTime}.
     */
    @NotNull
    public static final XiniCodec<OffsetDateTime> OFFSET_DATETIME = scalar(
            OffsetDateTime.class, false, "OFFSET_DATETIME");
    /**
     * Instant codec matching {@code getInstant}.
     */
    @NotNull
    public static final XiniCodec<Instant> INSTANT = scalar(Instant.class, false, "INSTANT");
    /**
     * Path codec matching {@code getPath}.
     */
    @NotNull
    public static final XiniCodec<Path> PATH = scalar(Path.class, false, "PATH");
    /**
     * URI codec matching {@code getUri}.
     */
    @NotNull
    public static final XiniCodec<URI> URI = scalar(URI.class, false, "URI");
    /**
     * UUID codec matching {@code getUuid}.
     */
    @NotNull
    public static final XiniCodec<UUID> UUID = scalar(UUID.class, false, "UUID");

    /**
     * Prevents utility-class instantiation.
     */
    private XiniCodecs() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a codec for a list value.
     *
     * @param <T> element type
     * @param element codec applied to every element
     * @return immutable list codec
     * @throws NullPointerException if {@code element} is {@code null}
     */
    @NotNull
    public static <T> XiniCodec<List<T>> listOf(@NotNull final XiniCodec<T> element) {
        return new ListCodec<>(Objects.requireNonNull(element, "element"));
    }

    /**
     * Creates a codec for a string-keyed map value or section.
     *
     * <p>A codec created directly as {@code mapOf(recordOf(type))} reads direct child sections as record entries.
     * Mapping or otherwise composing the record codec before passing it here produces a value codec, which reads map
     * values and does not treat child sections as entries.
     *
     * @param <T> entry value type
     * @param value codec applied to every entry value
     * @return immutable map codec
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static <T> XiniCodec<Map<String, T>> mapOf(@NotNull final XiniCodec<T> value) {
        return new MapCodec<>(Objects.requireNonNull(value, "value"));
    }

    /**
     * Creates an exact-name codec for one enum class.
     *
     * @param <E> enum type
     * @param type exact enum class
     * @return immutable enum codec
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if raw invocation supplies a non-enum class
     */
    @NotNull
    public static <E extends Enum<E>> XiniCodec<E> enumOf(@NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        if (!type.isEnum()) {
            throw new IllegalArgumentException(type.getName() + " is not an enum");
        }
        return new EnumCodec<>(type);
    }

    /**
     * Creates a public-lookup codec for one record class.
     *
     * <p>Creation checks only that {@code type} is a record. Decode reports an unreachable constructor as a binding
     * failure, while encode rejects an unreachable component accessor. Decode inside a record bind reports unknown keys
     * as that bind's {@link BindOptions} say; elsewhere, for example in a generic {@code get}, they are errors.
     *
     * @param <T> record type
     * @param type exact record class
     * @return immutable record codec
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if raw invocation supplies a non-record class
     * @throws de.splatgames.aether.xini.exception.XiniBindException when decoding cannot bind the record
     */
    @NotNull
    public static <T extends Record> XiniCodec<T> recordOf(@NotNull final Class<T> type) {
        return recordOf(type, MethodHandles.publicLookup());
    }

    /**
     * Creates a caller-lookup codec for one record class.
     *
     * <p>Creation checks only that {@code type} is a record. Decode reports an unreachable constructor as a binding
     * failure, while encode rejects an unreachable component accessor. Decode inside a record bind reports unknown keys
     * as that bind's {@link BindOptions} say; elsewhere, for example in a generic {@code get}, they are errors.
     *
     * @param <T> record type
     * @param type exact record class
     * @param lookup lookup used for accessors and nested records
     * @return immutable record codec
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if raw invocation supplies a non-record class
     * @throws de.splatgames.aether.xini.exception.XiniBindException when decoding cannot bind the record
     */
    @NotNull
    public static <T extends Record> XiniCodec<T> recordOf(@NotNull final Class<T> type,
                                                            @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(lookup, "lookup");
        if (!type.isRecord()) {
            throw new IllegalArgumentException(type.getName() + " is not a record");
        }
        return new RecordCodec<>(type, lookup);
    }

    /**
     * Creates a codec for quantities of one named quantity type.
     *
     * <p>Decoding reads the node as {@link de.splatgames.aether.xini.XiniSection#getQuantity(String)} does and then
     * requires the type's name: a quantity of another type fails with {@code XINI5001}, expected the given name, found
     * the name of the value's type. Only the name is compared; a type of that name declared with other units is
     * accepted, and its count is in the base unit of the file. Encoding writes the quantity and refuses one of
     * another name with an {@link IllegalArgumentException}.
     *
     * @param typeName name of the quantity type, as in {@code unit Ticks: long}
     * @return immutable codec whose {@code toString} shows the name
     * @throws NullPointerException if {@code typeName} is {@code null}
     * @throws IllegalArgumentException if the text cannot name a quantity type, such as {@code a::Ticks}, {@code int}
     *                                  or {@code List}
     */
    @NotNull
    public static XiniCodec<XiniQuantity> quantity(@NotNull final String typeName) {
        return new QuantityCodec(Objects.requireNonNull(typeName, "typeName"));
    }

    /**
     * Creates a codec that reads quantities of one named type into an application record.
     *
     * <p>The record has exactly one component of type {@code byte}, {@code short}, {@code int}, {@code long} or
     * {@link BigInteger}, never a boxed one, and receives the count in base units. Its canonical constructor and its
     * accessor must be reachable with {@link MethodHandles#publicLookup()}; for a record that is not public, use
     * {@link #quantityOf(String, Class, MethodHandles.Lookup)}. Decoding fails as {@link #quantity(String)} does; a
     * count that does not fit the component, and an exception of the constructor, fail with {@code XINI5055}, whose
     * reason is withheld for a secret value. Encoding writes the type name and the count, and the type is resolved
     * when the value is written to a key.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityCodecs :
     * final XiniConfig config = Xini.parse("""
     *         #xini 1
     *         unit Ticks: long { t = 1, sec = 20t }
     *         respawn: Ticks = 3sec
     *         """);
     * final Ticks direct = config.get("respawn", XiniCodecs.quantityOf("Ticks", Ticks.class));
     * final Wave wave = config.bind(Wave.class, BindOptions.defaults().withQuantity("Ticks", Ticks.class));
     * return List.of(direct.count(), wave.respawn().count());
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param recordType record class
     * @return immutable codec whose {@code toString} shows the two names
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text cannot name a quantity type, the record has not exactly one
     *                                  component of an accepted type, or the class, its constructor or its accessor is
     *                                  not reachable with the public lookup
     */
    @NotNull
    public static <T extends Record> XiniCodec<T> quantityOf(@NotNull final String typeName,
                                                             @NotNull final Class<T> recordType) {
        return quantityOf(typeName, recordType, MethodHandles.publicLookup());
    }

    /**
     * Creates a codec that reads quantities of one named type into an application record reached with a given lookup.
     *
     * <p>It behaves as {@link #quantityOf(String, Class)}, except that the record's constructor and accessor are
     * looked up with {@code lookup}; {@code MethodHandles.lookup()} of a class in the record's package reaches a
     * package-private record.
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param recordType record class
     * @param lookup lookup that reaches the canonical constructor and the accessor
     * @return immutable codec whose {@code toString} shows the two names
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text cannot name a quantity type, the record has not exactly one
     *                                  component of an accepted type, or the class, its constructor or its accessor is
     *                                  not reachable with the lookup
     */
    @NotNull
    public static <T extends Record> XiniCodec<T> quantityOf(@NotNull final String typeName,
                                                             @NotNull final Class<T> recordType,
                                                             @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(recordType, "recordType");
        Objects.requireNonNull(lookup, "lookup");
        return new QuantityRecordCodec<>(QuantityRecord.of(typeName, recordType, lookup));
    }

    /**
     * Requires the privileged carrier implemented by facade-created nodes.
     *
     * @param node public node view
     * @return privileged built-in operations
     * @throws XiniDecodeException if the node is foreign
     */
    @NotNull
    static NodeAccess access(@NotNull final XiniNode node) {
        if (node instanceof final NodeAccess access) {
            return access;
        }
        throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
    }

    /**
     * Creates one named scalar constant.
     *
     * @param <T> scalar type
     * @param type exact carrier class
     * @param size size conversion flag
     * @param name constant name
     * @return scalar codec
     */
    @NotNull
    private static <T> XiniCodec<T> scalar(@NotNull final Class<T> type, final boolean size,
                                           @NotNull final String name) {
        return new ScalarCodec<>(type, size, "XiniCodecs." + name);
    }
}
