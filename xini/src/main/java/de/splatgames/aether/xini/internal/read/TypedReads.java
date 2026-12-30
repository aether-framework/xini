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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Converts located entries to supported Java targets without throwing facade exceptions.
 *
 * <p>Failures retain only type names, a bounded position and fixed explanatory text. Conversion is iterative in the
 * model layer and the direct element loops here are linear in the number of list or map members.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypedReads {

    /**
     * Selects scalar, list or map conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Shape {
        /**
         * One scalar result.
         */
        SCALAR,
        /**
         * An ordered list of scalar results.
         */
        LIST,
        /**
         * An insertion-ordered string-keyed map of scalar results.
         */
        MAP
    }

    /**
     * Prevents construction of the static conversion driver.
     *
     * @throws AssertionError always
     */
    private TypedReads() {
        throw new AssertionError("no instances");
    }

    /**
     * Applies the strict string rule to the outcome of a string read: a key declared with another type than
     * {@code string} or {@code string?} is a type mismatch, whatever text its value has.
     *
     * <p>A key without a declared type, an absent value and a computed value are left as they are.
     *
     * @param <T> result type of the read
     * @param located resolved entry
     * @param outcome outcome of the ordinary read
     * @return the outcome, or a type mismatch that names the strict option and another accessor
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static <T> ReadOutcome<T> declaredStringOnly(@NotNull final EntryRead located,
                                                        @NotNull final ReadOutcome<T> outcome) {
        final XiniType declared = located.declaredType();
        if (declared == null || XiniType.STRING.equals(declared.nonOptional())
                || outcome instanceof ReadOutcome.Absent<T> || outcome instanceof ReadOutcome.Computed<T>) {
            return outcome;
        }
        final String accessor = accessorOf(declared.nonOptional());
        return new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, "string", declared.name(), "", false,
                accessor == null
                        ? "`strictStrings()` is set; `getString` reads only strings"
                        : "`strictStrings()` is set; read it with `" + accessor + "` or `lenient().getString`");
    }

    /**
     * Names the getter that reads a value of a declared scalar type.
     *
     * @param type declared type without the optional marker
     * @return the getter name, or {@code null} when the type has no getter of its own
     * @since 0.2.0
     */
    @Nullable
    private static String accessorOf(@NotNull final XiniType type) {
        return switch (type.kind()) {
            case BOOLEAN -> "getBoolean";
            case INTEGER -> XiniType.BIGINT.equals(type) ? "getBigInt" : XiniType.LONG.equals(type)
                    ? "getLong" : "getInt";
            case FLOAT -> XiniType.FLOAT.equals(type) ? "getFloat" : "getDouble";
            case DECIMAL -> "getDecimal";
            case DURATION -> "getDuration";
            case SIZE -> "getSize";
            case QUANTITY -> "getQuantity";
            case TEMPORAL -> XiniType.DATE.equals(type) ? "getDate" : XiniType.TIME.equals(type) ? "getTime"
                    : XiniType.OFFSET_DATETIME.equals(type) ? "getOffsetDateTime" : "getDateTime";
            case TEXT, PERIOD, LIST, MAP, STRUCT, TYPED, SCRIPT, SECRET -> null;
        };
    }

    /**
     * Reads one scalar target.
     *
     * @param <T> result type
     * @param located located entry state
     * @param target Java target
     * @param shape required shape; must be scalar
     * @param lenient whether narrow text parsing is enabled
     * @return non-throwing read outcome
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code shape} is not scalar
     */
    @NotNull
    public static <T> ReadOutcome<T> read(@NotNull final EntryRead located, @NotNull final JavaTarget<T> target,
                                          @NotNull final Shape shape, final boolean lenient) {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(shape, "shape");
        if (shape != Shape.SCALAR) {
            throw new IllegalArgumentException("read requires SCALAR shape");
        }
        return scalar(located, target, lenient, true);
    }

    /**
     * Reads an ordered list of scalar targets.
     *
     * @param <T> element type
     * @param located located entry state
     * @param target element target
     * @param lenient whether narrow text parsing is enabled for elements
     * @return non-throwing list outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <T> ReadOutcome<List<T>> list(@NotNull final EntryRead located,
                                                @NotNull final JavaTarget<T> target, final boolean lenient) {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(target, "target");
        final ReadOutcome<List<T>> terminal = terminal(located);
        if (terminal != null) {
            return terminal;
        }
        final XiniValue accessed = accessed(located, target, Shape.LIST);
        final XiniType lattice = target.latticeType();
        if (lattice != null && target.kind() == JavaTarget.Kind.DIRECT) {
            final XiniConversion.Outcome converted = conversion(accessed, XiniType.listOf(lattice), lenient);
            return mapCompositeOutcome(converted, accessed, XiniType.listOf(lattice), target, Shape.LIST, lenient,
                    accessed instanceof XiniValue.Secret);
        }
        final XiniValue unmasked = reveal(accessed);
        if (!(unmasked instanceof final XiniValue.ListValue list)) {
            return mismatch(target, "List<" + target.expected() + '>', accessed.type().name(), "", false, null);
        }
        final List<T> result = new ArrayList<>(list.elements().size());
        final boolean secret = accessed instanceof XiniValue.Secret;
        for (int index = 0; index < list.elements().size(); index++) {
            final XiniValue elementValue = secret ? XiniValue.secret(list.elements().get(index))
                    : list.elements().get(index);
            final ReadOutcome<T> element = scalarValue(elementValue, target, lenient, !lenient && !secret);
            if (element instanceof final ReadOutcome.Value<T> success) {
                result.add(success.value());
            } else if (element instanceof final ReadOutcome.Fault<T> fault) {
                final String at = secret ? "" : '[' + Integer.toString(index) + ']';
                final boolean lenientReads = !lenient && !secret && target.hasLenientGetter()
                        && list(located, target, true) instanceof ReadOutcome.Value<List<T>>;
                return copyFault(fault, at, lenientReads);
            }
        }
        return new ReadOutcome.Value<>(List.copyOf(result));
    }

    /**
     * Reads an insertion-ordered map of scalar targets.
     *
     * @param <T> value type
     * @param located located entry state
     * @param target map value target
     * @param lenient whether narrow text parsing is enabled for values
     * @return non-throwing map outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <T> ReadOutcome<Map<String, T>> map(@NotNull final EntryRead located,
                                                      @NotNull final JavaTarget<T> target, final boolean lenient) {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(target, "target");
        final ReadOutcome<Map<String, T>> terminal = terminal(located);
        if (terminal != null) {
            return terminal;
        }
        final XiniValue accessed = accessed(located, target, Shape.MAP);
        final XiniType lattice = target.latticeType();
        if (lattice != null && target.kind() == JavaTarget.Kind.DIRECT) {
            final XiniConversion.Outcome converted = conversion(accessed, XiniType.mapOf(lattice), lenient);
            return mapCompositeOutcome(converted, accessed, XiniType.mapOf(lattice), target, Shape.MAP, lenient,
                    accessed instanceof XiniValue.Secret);
        }
        final XiniValue unmasked = reveal(accessed);
        if (!(unmasked instanceof final XiniValue.MapValue map)) {
            return mismatch(target, "Map<string, " + target.expected() + '>', accessed.type().name(), "", false,
                    null);
        }
        final LinkedHashMap<String, T> result = new LinkedHashMap<>();
        final boolean secret = accessed instanceof XiniValue.Secret;
        for (final Map.Entry<String, XiniValue> entry : map.entries().entrySet()) {
            final XiniValue entryValue = secret ? XiniValue.secret(entry.getValue()) : entry.getValue();
            final ReadOutcome<T> value = scalarValue(entryValue, target, lenient, false);
            if (value instanceof final ReadOutcome.Value<T> success) {
                result.put(entry.getKey(), success.value());
            } else if (value instanceof final ReadOutcome.Fault<T> fault) {
                final String at = secret ? "" : mapPosition(entry.getKey());
                return copyFault(fault, at, false);
            }
        }
        return new ReadOutcome.Value<>(Collections.unmodifiableMap(result));
    }

    /**
     * Maps absence and computation before touching a value.
     *
     * @param <T> requested result type
     * @param located located state
     * @return terminal outcome, or null for a value
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> ReadOutcome<T> terminal(@NotNull final EntryRead located) {
        return switch (located.kind()) {
            case ABSENT -> new ReadOutcome.Absent<>(located.isSection());
            case COMPUTED -> new ReadOutcome.Computed<>();
            case VALUE -> null;
        };
    }

    /**
     * Reads a scalar located state.
     *
     * @param <T> result type
     * @param located located state
     * @param target target row
     * @param lenient lenient flag
     * @param help whether strict failures may probe the lenient rule
     * @return scalar outcome
     */
    @NotNull
    private static <T> ReadOutcome<T> scalar(@NotNull final EntryRead located, @NotNull final JavaTarget<T> target,
                                             final boolean lenient, final boolean help) {
        final ReadOutcome<T> terminal = terminal(located);
        if (terminal != null) {
            return terminal;
        }
        final XiniValue accessed = accessed(located, target, Shape.SCALAR);
        return scalarValue(accessed, target, lenient, help);
    }

    /**
     * Applies one scalar conversion rule.
     *
     * @param <T> result type
     * @param value accessed value
     * @param target target row
     * @param lenient lenient flag
     * @param help whether strict failures may probe the lenient rule
     * @return scalar outcome
     */
    @NotNull
    private static <T> ReadOutcome<T> scalarValue(@NotNull final XiniValue value,
                                                  @NotNull final JavaTarget<T> target,
                                                  final boolean lenient, final boolean help) {
        if (target.kind() == JavaTarget.Kind.ENUM) {
            return enumValue(value, target, lenient, help);
        }
        if (target.kind() == JavaTarget.Kind.QUANTITY) {
            return quantityValue(value, target);
        }
        if (target == JavaTarget.STRING && isComposite(reveal(value))) {
            return mismatch(target, target.expected(), value.type().name(), "", false, null);
        }
        final XiniType lattice = target.latticeType();
        if (lattice == null) {
            return textRule(value, target);
        }
        final XiniConversion.Outcome outcome = conversion(value, lattice, lenient);
        if (outcome instanceof final XiniConversion.Converted converted) {
            return adapt(converted.value(), value, target);
        }
        final ReadOutcome.Fault<T> fault = conversionFault(outcome);
        if (!lenient && isMeasure(lattice) && reveal(value) instanceof XiniValue.Quantity) {
            return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), fault.at(), false,
                    fault.detail(), ReadOutcome.QuantityAdvice.COUNT);
        }
        if (help && !lenient && !(value instanceof XiniValue.Secret) && target.hasLenientGetter()
                && scalarValue(value, target, true, false) instanceof ReadOutcome.Value<T>) {
            return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), fault.at(), true,
                    fault.detail());
        }
        return fault;
    }

    /**
     * Reports whether a value is a list, a map or a structure, which have no single text.
     *
     * @param value revealed value
     * @return whether a string read refuses the value
     */
    private static boolean isComposite(@NotNull final XiniValue value) {
        return value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue
                || value instanceof XiniValue.Struct;
    }

    /**
     * Reports whether a type is read by a numeric, duration or size accessor.
     *
     * @param type requested type
     * @return whether the count of a quantity may be what the caller is after
     */
    private static boolean isMeasure(@NotNull final XiniType type) {
        return type.kind() == XiniValueKind.INTEGER || type.equals(XiniType.FLOAT) || type.equals(XiniType.DOUBLE)
                || type.equals(XiniType.DECIMAL) || type.equals(XiniType.DURATION) || type.equals(XiniType.SIZE);
    }

    /**
     * Takes the quantity out of a value without converting anything.
     *
     * <p>Text never becomes a quantity here, because a strict read has no type to parse it with.
     *
     * @param <T> result type
     * @param value accessed value
     * @param target quantity target
     * @return quantity of the value or a mismatch
     */
    @NotNull
    private static <T> ReadOutcome<T> quantityValue(@NotNull final XiniValue value,
                                                    @NotNull final JavaTarget<T> target) {
        if (reveal(value) instanceof final XiniValue.Quantity quantity) {
            return new ReadOutcome.Value<>(target.type().cast(quantity.value()));
        }
        return new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, target.expected(), value.type().name(), "",
                false, null, value instanceof XiniValue.Text ? ReadOutcome.QuantityAdvice.DECLARE
                : ReadOutcome.QuantityAdvice.NONE);
    }

    /**
     * Applies strict or lenient lattice conversion.
     *
     * @param value value to convert
     * @param requested requested type
     * @param lenient lenient flag
     * @return model conversion outcome
     * @throws NullPointerException if a required argument is null
     */
    @NotNull
    private static XiniConversion.Outcome conversion(@NotNull final XiniValue value,
                                                      @NotNull final XiniType requested,
                                                      final boolean lenient) {
        return lenient ? SecretValues.convertLenient(value, requested) : SecretValues.convert(value, requested);
    }

    /**
     * Returns the level-specific untyped value without revealing a secret.
     *
     * <p>Undeclared INI text is classified on access. Every other value is returned as stored.
     *
     * @param located located value result
     * @return stored or classified value
     * @throws NullPointerException if {@code located} is {@code null}
     * @throws IllegalStateException if the result has no ordinary value
     */
    @NotNull
    public static XiniValue value(@NotNull final EntryRead located) {
        Objects.requireNonNull(located, "located");
        final XiniValue stored = located.value();
        final boolean declared = located.declaredType() != null;
        if (!located.isIniLevel() || declared) {
            return stored;
        }
        if (stored instanceof final XiniValue.Secret secret) {
            return XiniValue.secret(LiteralClassifier.accessValue(SecretValues.reveal(secret)));
        }
        return LiteralClassifier.accessValue(stored);
    }

    /**
     * Selects the level-specific value seen by conversion.
     *
     * @param located located state
     * @param target target row
     * @param shape requested shape
     * @return stored or classified value
     */
    @NotNull
    private static XiniValue accessed(@NotNull final EntryRead located, @NotNull final JavaTarget<?> target,
                                      @NotNull final Shape shape) {
        if (shape == Shape.SCALAR && target == JavaTarget.STRING) {
            return located.value();
        }
        return value(located);
    }

    /**
     * Maps a model conversion failure to access vocabulary.
     *
     * @param <T> result type
     * @param outcome failed model outcome
     * @return value-free access fault
     * @throws IllegalArgumentException if {@code outcome} is successful
     */
    @NotNull
    private static <T> ReadOutcome.Fault<T> conversionFault(@NotNull final XiniConversion.Outcome outcome) {
        if (outcome instanceof final XiniConversion.Mismatch mismatch) {
            return new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, mismatch.requested().name(),
                    mismatch.value().type().name(), mismatch.at(), false, null);
        }
        if (outcome instanceof final XiniConversion.OutOfRange range) {
            return new ReadOutcome.Fault<>(XiniAccessCodes.NOT_REPRESENTABLE, range.requested().name(),
                    range.value().type().name(), range.at(), false, null);
        }
        if (outcome instanceof final XiniConversion.Unparsable unparsable) {
            return new ReadOutcome.Fault<>(XiniAccessCodes.NOT_LENIENT, unparsable.requested().name(),
                    unparsable.value().type().name(), unparsable.at(), false, null);
        }
        throw new IllegalArgumentException("a successful conversion is not a fault");
    }

    /**
     * Adapts a model carrier to the requested Java class.
     *
     * @param <T> result type
     * @param carrier converted model carrier
     * @param source accessed source value
     * @param target Java target
     * @return adapted value or representation fault
     * @throws IllegalStateException if a text-rule or unknown target reaches the lattice adapter
     */
    @NotNull
    private static <T> ReadOutcome<T> adapt(@NotNull final Object carrier, @NotNull final XiniValue source,
                                            @NotNull final JavaTarget<T> target) {
        final Object result;
        switch (target.kind()) {
            case DIRECT -> result = carrier;
            case BYTE -> result = Byte.valueOf(((Integer) carrier).byteValue());
            case SHORT -> result = Short.valueOf(((Integer) carrier).shortValue());
            case CHARACTER -> {
                final String text = (String) carrier;
                if (text.codePointCount(0, text.length()) != 1) {
                    return new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, target.expected(),
                            source.type().name(), "", false, null);
                }
                if (text.length() != 1) {
                    return new ReadOutcome.Fault<>(XiniAccessCodes.NOT_REPRESENTABLE, target.expected(),
                            source.type().name(), "", false,
                            "the character lies outside the Basic Multilingual Plane; read it as a String");
                }
                result = Character.valueOf(text.charAt(0));
            }
            case INSTANT -> result = ((OffsetDateTime) carrier).toInstant();
            case PATH, URI, UUID, ENUM, QUANTITY -> throw new IllegalStateException(
                    "text-rule target reached lattice adapter");
            default -> throw new IllegalStateException("unknown Java target");
        }
        return new ReadOutcome.Value<>(target.type().cast(result));
    }

    /**
     * Parses one decoded text value as a path, URI or UUID.
     *
     * @param <T> result type
     * @param value accessed value
     * @param target text-rule target
     * @return parsed value or mismatch
     * @throws IllegalStateException if a lattice or unknown target reaches the text parser
     */
    @NotNull
    private static <T> ReadOutcome<T> textRule(@NotNull final XiniValue value,
                                               @NotNull final JavaTarget<T> target) {
        final String text = strictText(value, false);
        if (text == null) {
            return mismatch(target, target.expected(), value.type().name(), "", false, null);
        }
        try {
            final Object result;
            final String detail;
            switch (target.kind()) {
                case PATH -> {
                    result = Path.of(text);
                    detail = "the text is not a valid path";
                }
                case URI -> {
                    result = new URI(text);
                    detail = "the text is not a valid uri";
                }
                case UUID -> {
                    final UUID uuid = UUID.fromString(text);
                    if (text.length() != 36 || !asciiEqual(uuid.toString(), text)) {
                        return mismatch(target, target.expected(), value.type().name(), "", false,
                                "the text is not a valid uuid");
                    }
                    result = uuid;
                    detail = "the text is not a valid uuid";
                }
                case DIRECT, BYTE, SHORT, CHARACTER, INSTANT, ENUM, QUANTITY -> throw new IllegalStateException(
                        "non-text target reached text parser");
                default -> throw new IllegalStateException("unknown Java target");
            }
            Objects.requireNonNull(detail, "detail");
            return new ReadOutcome.Value<>(target.type().cast(result));
        } catch (final InvalidPathException exception) {
            return mismatch(target, target.expected(), value.type().name(), "", false,
                    "the text is not a valid path");
        } catch (final URISyntaxException exception) {
            return mismatch(target, target.expected(), value.type().name(), "", false,
                    "the text is not a valid uri");
        } catch (final IllegalArgumentException exception) {
            return mismatch(target, target.expected(), value.type().name(), "", false,
                    "the text is not a valid uuid");
        }
    }

    /**
     * Matches one enum target.
     *
     * @param <T> requested enum type
     * @param value accessed value
     * @param target enum target
     * @param lenient lenient flag
     * @param help whether strict failure may probe lenient matching
     * @return enum value or fault
     */
    @NotNull
    private static <T> ReadOutcome<T> enumValue(@NotNull final XiniValue value,
                                                @NotNull final JavaTarget<T> target,
                                                final boolean lenient, final boolean help) {
        final String text;
        if (lenient) {
            final XiniValue revealed = reveal(value);
            if (revealed instanceof XiniValue.ListValue || revealed instanceof XiniValue.MapValue
                    || revealed instanceof XiniValue.Struct) {
                return mismatch(target, target.expected(), value.type().name(), "", false, null);
            }
            final XiniConversion.Outcome converted = SecretValues.convert(value, XiniType.STRING);
            if (!(converted instanceof final XiniConversion.Converted success)) {
                return mismatch(target, target.expected(), value.type().name(), "", false, null);
            }
            text = (String) success.value();
        } else {
            text = strictText(value, true);
            if (text == null) {
                return mismatch(target, target.expected(), value.type().name(), "", false, null);
            }
        }
        final Class<? extends Enum<?>> enumClass = enumClass(target.type());
        final Enum<?> constant;
        final List<String> ambiguous;
        if (lenient) {
            final EnumNames.Match<?> match = lenientEnum(enumClass, text);
            constant = match.constant();
            ambiguous = match.ambiguous();
        } else {
            constant = exactEnum(enumClass, text);
            ambiguous = List.of();
        }
        if (constant != null) {
            return new ReadOutcome.Value<>(target.type().cast(constant));
        }
        final String listing = EnumNames.listing(enumClass);
        final boolean secret = value instanceof XiniValue.Secret;
        final String note = !secret && ambiguous.size() >= 2
                ? '`' + ambiguous.get(0) + "` and `" + ambiguous.get(1) + "` both match" : "";
        final String detail = note + '\u001f' + listing;
        final boolean lenientReads = help && !lenient && !secret
                && enumValue(value, target, true, false) instanceof ReadOutcome.Value<T>;
        return new ReadOutcome.Fault<>(XiniAccessCodes.ENUM_CONSTANT_UNKNOWN, target.expected(), value.type().name(),
                "", lenientReads, detail);
    }

    /**
     * Casts a validated enum class for metadata helpers.
     *
     * @param type validated enum class
     * @return enum class
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static Class<? extends Enum<?>> enumClass(@NotNull final Class<?> type) {
        return (Class<? extends Enum<?>>) type;
    }

    /**
     * Calls exact matching across an erased enum type.
     *
     * @param type enum class
     * @param text decoded text
     * @return exact constant or null
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Enum<?> exactEnum(@NotNull final Class<? extends Enum<?>> type, @NotNull final String text) {
        return EnumNames.exact((Class) type, text);
    }

    /**
     * Calls lenient matching across an erased enum type.
     *
     * @param type enum class
     * @param text scalar view
     * @return match result
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static EnumNames.Match<?> lenientEnum(@NotNull final Class<? extends Enum<?>> type,
                                                   @NotNull final String text) {
        return EnumNames.lenient((Class) type, text);
    }

    /**
     * Returns decoded text accepted by strict text-rule targets.
     *
     * @param value accessed value
     * @param enumRule whether path and URI typed text is refused
     * @return decoded text or null
     */
    @Nullable
    private static String strictText(@NotNull final XiniValue value, final boolean enumRule) {
        final XiniValue revealed = reveal(value);
        if (revealed instanceof final XiniValue.Text text) {
            return text.value();
        }
        if (revealed instanceof final XiniValue.Typed typed
                && (!enumRule || (!typed.type().equals(XiniType.PATH) && !typed.type().equals(XiniType.URI)))) {
            return typed.value();
        }
        return null;
    }

    /**
     * Reveals one secret for a typed conversion only.
     *
     * @param value possibly masked value
     * @return unmasked value
     */
    @NotNull
    private static XiniValue reveal(@NotNull final XiniValue value) {
        return SecretValues.unmask(value);
    }

    /**
     * Maps a converted list or map carrier and its first failure.
     *
     * @param <T> scalar type
     * @param <C> composite carrier type
     * @param outcome model outcome
     * @param accessed accessed input value
     * @param requested requested composite type
     * @param target scalar target
     * @param shape composite shape
     * @param lenient lenient flag
     * @param secret whether the top-level value is secret
     * @return converted composite outcome
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T, C> ReadOutcome<C> mapCompositeOutcome(@NotNull final XiniConversion.Outcome outcome,
                                                             @NotNull final XiniValue accessed,
                                                             @NotNull final XiniType requested,
                                                             @NotNull final JavaTarget<T> target,
                                                             @NotNull final Shape shape, final boolean lenient,
                                                             final boolean secret) {
        if (outcome instanceof final XiniConversion.Converted converted) {
            final Object carrier = converted.value();
            if (target.kind() == JavaTarget.Kind.DIRECT) {
                return new ReadOutcome.Value<>((C) carrier);
            }
            if (shape == Shape.LIST) {
                final List<?> source = (List<?>) carrier;
                final List<T> result = new ArrayList<>(source.size());
                for (final Object item : source) {
                    final ReadOutcome<T> adapted = adapt(item, XiniValue.of(""), target);
                    if (adapted instanceof final ReadOutcome.Value<T> success) {
                        result.add(success.value());
                    }
                }
                return new ReadOutcome.Value<>((C) List.copyOf(result));
            }
            final Map<String, ?> source = (Map<String, ?>) carrier;
            final LinkedHashMap<String, T> result = new LinkedHashMap<>();
            for (final Map.Entry<String, ?> entry : source.entrySet()) {
                final ReadOutcome<T> adapted = adapt(entry.getValue(), XiniValue.of(""), target);
                if (adapted instanceof final ReadOutcome.Value<T> success) {
                    result.put(entry.getKey(), success.value());
                }
            }
            return new ReadOutcome.Value<>((C) Collections.unmodifiableMap(result));
        }
        final ReadOutcome.Fault<T> fault = conversionFault(outcome);
        final XiniType stored = reveal(accessed).type().nonOptional();
        final XiniType storedElement = shape == Shape.LIST ? stored.elementType() : stored.valueType();
        final XiniType requestedElement = target.latticeType();
        if (!lenient && storedElement != null && storedElement.nonOptional().kind() == XiniValueKind.QUANTITY
                && requestedElement != null && isMeasure(requestedElement)) {
            return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), secret ? "" : fault.at(),
                    false, fault.detail(), ReadOutcome.QuantityAdvice.ELEMENT_COUNT);
        }
        final boolean lenientReads = !lenient && !secret && shape == Shape.LIST
                && fault.code() == XiniAccessCodes.TYPE_MISMATCH && target.hasLenientGetter()
                && conversion(accessed, requested, true) instanceof XiniConversion.Converted;
        final String at = secret ? "" : fault.at();
        return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), at, lenientReads,
                fault.detail());
    }

    /**
     * Creates a type-mismatch fault.
     *
     * @param <T> requested type
     * @param target target row
     * @param expected requested type display
     * @param found stored type display
     * @param at nested position
     * @param lenientReads lenient-help flag
     * @param detail fixed detail
     * @return mismatch fault
     * @throws NullPointerException if a required argument is null
     */
    @NotNull
    private static <T> ReadOutcome.Fault<T> mismatch(@NotNull final JavaTarget<?> target,
                                                     @NotNull final String expected, @NotNull final String found,
                                                     @NotNull final String at, final boolean lenientReads,
                                                     @Nullable final String detail) {
        Objects.requireNonNull(target, "target");
        return new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, expected, found, at, lenientReads, detail);
    }

    /**
     * Copies a scalar fault with a containing position.
     *
     * @param <T> requested type
     * @param <C> composite type
     * @param fault scalar fault
     * @param at containing position
     * @param lenientReads lenient-help flag
     * @return composite fault
     */
    @NotNull
    private static <T, C> ReadOutcome.Fault<C> copyFault(@NotNull final ReadOutcome.Fault<T> fault,
                                                         @NotNull final String at, final boolean lenientReads) {
        if (fault.advice() == ReadOutcome.QuantityAdvice.COUNT) {
            return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), at, false,
                    fault.detail(), ReadOutcome.QuantityAdvice.ELEMENT_COUNT);
        }
        return new ReadOutcome.Fault<>(fault.code(), fault.expected(), fault.found(), at, lenientReads,
                fault.detail());
    }

    /**
     * Builds the deterministic position of a map value.
     *
     * @param key map key
     * @return bounded quoted position
     */
    @NotNull
    private static String mapPosition(@NotNull final String key) {
        final String display = Bounded.head(key).replace("\\", "\\\\").replace("\"", "\\\"");
        return "[\"" + display + "\"]";
    }

    /**
     * Compares canonical UUID text with ASCII-only case folding.
     *
     * @param left canonical lower-case text
     * @param right input text
     * @return whether they differ only by ASCII case
     */
    private static boolean asciiEqual(@NotNull final String left, @NotNull final String right) {
        if (left.length() != right.length()) {
            return false;
        }
        for (int index = 0; index < left.length(); index++) {
            final char candidate = right.charAt(index);
            final char folded = candidate >= 'A' && candidate <= 'Z'
                    ? (char) (candidate + ('a' - 'A')) : candidate;
            if (left.charAt(index) != folded) {
                return false;
            }
        }
        return true;
    }
}
