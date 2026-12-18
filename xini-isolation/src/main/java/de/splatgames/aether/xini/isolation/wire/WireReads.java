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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniConversion;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Reads wire scalars with fixed payload-free failure reasons.
 *
 * <p>Every conversion from the JSON tree to a Java scalar passes through these readers. Framework scalar codecs are not
 * used because their failure text includes the rejected value. Member prefixes and decimal array indices are added by
 * callers; no map key or scalar content is ever used as a pointer segment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireReads {

    /**
     * Finite upper bound for a decoded data string; the JSON parser's configured length limit is normally stricter.
     */
    static final int MAX_DATA_CHARS = 2_147_483_639;

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private WireReads() {
        throw new AssertionError("no instances");
    }

    /**
     * Requires an object without exposing the supplied value.
     *
     * @param value candidate JSON value
     * @return the object
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if {@code value} is not an object
     */
    @NotNull
    static JsonObject object(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof JsonObject object) {
            return object;
        }
        throw new JsonDecodeException("expected an object");
    }

    /**
     * Requires an array without exposing the supplied value.
     *
     * @param value candidate JSON value
     * @return the array
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if {@code value} is not an array
     */
    @NotNull
    static JsonArray array(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof JsonArray array) {
            return array;
        }
        throw new JsonDecodeException("expected an array");
    }

    /**
     * Requires one object member as an object.
     *
     * @param object containing object
     * @param name fixed member name
     * @return required object member
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent or not an object
     */
    @NotNull
    static JsonObject object(@NotNull final JsonObject object, @NotNull final String name) {
        return atMember(object, name, WireReads::object);
    }

    /**
     * Requires one object member as an array and bounds its size before iteration.
     *
     * @param object containing object
     * @param name fixed member name
     * @param maximum greatest accepted element count
     * @return required bounded array
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent, is not an array or exceeds {@code maximum}
     */
    @NotNull
    static JsonArray array(@NotNull final JsonObject object, @NotNull final String name, final int maximum) {
        final JsonArray result = atMember(object, name, WireReads::array);
        if (result.size() > maximum) {
            throw new JsonDecodeException("the array is too long").within(name);
        }
        return result;
    }

    /**
     * Requires one bounded string member.
     *
     * @param object containing object
     * @param name fixed member name
     * @param maximum greatest accepted UTF-16 length
     * @return exact string content
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent, not a string or too long
     */
    @NotNull
    static String string(@NotNull final JsonObject object, @NotNull final String name, final int maximum) {
        final JsonValue value = require(object, name);
        try {
            return string(value, maximum);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
    }

    /**
     * Reads an optional bounded string member.
     *
     * @param object containing object
     * @param name fixed member name
     * @param maximum greatest accepted UTF-16 length
     * @return exact content, or {@code null} when the member is absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if a present member is not a bounded string
     */
    @Nullable
    static String optionalString(@NotNull final JsonObject object, @NotNull final String name, final int maximum) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        final JsonValue value = object.find(name);
        if (value == null) {
            return null;
        }
        try {
            return string(value, maximum);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
    }

    /**
     * Requires a bounded JSON string value.
     *
     * @param value candidate value
     * @param maximum greatest accepted UTF-16 length
     * @return exact string content
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if the value is not a string or is too long
     */
    @NotNull
    static String string(@NotNull final JsonValue value, final int maximum) {
        Objects.requireNonNull(value, "value");
        if (!(value instanceof JsonString string)) {
            throw new JsonDecodeException("expected a string");
        }
        if (string.value().length() > maximum) {
            throw new JsonDecodeException("the string is too long");
        }
        return string.value();
    }

    /**
     * Requires one boolean member.
     *
     * @param object containing object
     * @param name fixed member name
     * @return primitive boolean
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent or not boolean
     */
    static boolean bool(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = require(object, name);
        if (!(value instanceof JsonBoolean bool)) {
            throw new JsonDecodeException("expected a boolean").within(name);
        }
        return bool.value();
    }

    /**
     * Requires one structural integer in an inclusive range.
     *
     * @param object containing object
     * @param name fixed member name
     * @param minimum inclusive lower bound
     * @param maximum inclusive upper bound
     * @return checked primitive value
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent, not a canonical JSON integer or out of range
     */
    static int structuralInt(@NotNull final JsonObject object, @NotNull final String name, final int minimum,
                             final int maximum) {
        final JsonValue value = require(object, name);
        if (!(value instanceof JsonNumber number) || !isCanonicalInteger(number.lexeme())) {
            throw new JsonDecodeException("expected a structural integer").within(name);
        }
        final long parsed;
        try {
            parsed = Long.parseLong(number.lexeme());
        } catch (final NumberFormatException failure) {
            throw new JsonDecodeException("the structural integer is out of range").within(name);
        }
        if (parsed < minimum || parsed > maximum) {
            throw new JsonDecodeException("the structural integer is out of range").within(name);
        }
        return (int) parsed;
    }

    /**
     * Requires an index member below an exclusive bound.
     *
     * @param object containing object
     * @param name fixed member name
     * @param bound exclusive upper bound
     * @return checked non-negative index
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent or not in {@code [0, bound)}
     */
    static int index(@NotNull final JsonObject object, @NotNull final String name, final int bound) {
        return structuralInt(object, name, 0, bound - 1);
    }

    /**
     * Requires canonical signed decimal integer text.
     *
     * @param object containing object
     * @param name fixed member name
     * @param maximumChars greatest accepted UTF-16 length
     * @return exact canonical text
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent, malformed or too long
     */
    @NotNull
    static String integer(@NotNull final JsonObject object, @NotNull final String name, final int maximumChars) {
        final String text = string(object, name, MAX_DATA_CHARS);
        if (text.length() > maximumChars) {
            throw new JsonDecodeException("the integer is too long").within(name);
        }
        if (!isCanonicalInteger(text)) {
            throw new JsonDecodeException("the integer is not in canonical form").within(name);
        }
        return text;
    }

    /**
     * Requires canonical value integer text within the model digit bound.
     *
     * <p>The wire permits a leading minus sign in addition to the 4,096 magnitude digits. A positive value therefore
     * has one fewer permitted UTF-16 unit than a negative value at the shared character bound.
     *
     * @param object containing object
     * @param name fixed member name
     * @return exact canonical text with at most 4,096 digits
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent, malformed or has too many digits
     */
    @NotNull
    static String valueInteger(@NotNull final JsonObject object, @NotNull final String name) {
        final String text = integer(object, name, XiniWire.MAX_NUMBER_CHARS);
        final int digits = text.charAt(0) == '-' ? text.length() - 1 : text.length();
        if (digits > XiniConversion.MAX_NUMBER_DIGITS) {
            throw new JsonDecodeException("the integer is too long").within(name);
        }
        return text;
    }

    /**
     * Reports whether text uses the one accepted signed decimal integer spelling.
     *
     * @param text candidate text
     * @return whether the grammar is {@code 0|-?[1-9][0-9]*}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static boolean isCanonicalInteger(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return false;
        }
        int index = 0;
        if (text.charAt(0) == '-') {
            if (text.length() == 1) {
                return false;
            }
            index = 1;
        }
        final char first = text.charAt(index);
        if (first == '0') {
            return index == 0 && text.length() == 1;
        }
        if (first < '1' || first > '9') {
            return false;
        }
        for (index++; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit < '0' || unit > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Decodes one path array while keeping payload text out of failures.
     *
     * @param value candidate path representation
     * @return decoded normalized path
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if the shape or a segment is invalid
     */
    @NotNull
    static XiniPath path(@NotNull final JsonValue value) {
        final JsonArray array = array(value);
        if (array.size() > XiniPath.MAX_LENGTH) {
            throw new JsonDecodeException("the path has too many segments");
        }
        final String[] segments = new String[array.size()];
        for (int index = 0; index < array.size(); index++) {
            try {
                segments[index] = string(array.get(index), MAX_DATA_CHARS);
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index));
            }
        }
        try {
            return XiniPath.of(segments);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the path is invalid");
        }
    }

    /**
     * Verifies that an object contains no member outside a fixed schema.
     *
     * <p>The pointer uses a fixed {@code member} segment rather than the unknown input name, keeping
     * attacker-controlled member text out of every failure view.
     *
     * @param object object to inspect
     * @param allowed complete allowed member names
     * @throws NullPointerException if an argument or allowed name is {@code null}
     * @throws JsonDecodeException if an unknown member is present
     */
    static void exactMembers(@NotNull final JsonObject object, @NotNull final String... allowed) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(allowed, "allowed");
        final Set<String> names = new HashSet<>(Arrays.asList(allowed));
        for (final String allowedName : names) {
            Objects.requireNonNull(allowedName, "allowed contains null");
        }
        for (final String actual : object.members().keySet()) {
            if (!names.contains(actual)) {
                throw new JsonDecodeException("the member is not part of the format").within("member");
            }
        }
    }

    /**
     * Requires one present member while retaining the framework's fixed missing-member reason.
     *
     * @param object containing object
     * @param name fixed member name
     * @return present JSON value
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent
     */
    @NotNull
    private static JsonValue require(@NotNull final JsonObject object, @NotNull final String name) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        return object.require(name);
    }

    /**
     * Applies an object-valued member conversion and prefixes its fixed member name.
     *
     * @param <T> decoded type
     * @param object containing object
     * @param name fixed member name
     * @param reader scalar reader
     * @return decoded member
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if the member is absent or rejected by {@code reader}
     */
    @NotNull
    private static <T> T atMember(@NotNull final JsonObject object, @NotNull final String name,
                                  @NotNull final Reader<T> reader) {
        Objects.requireNonNull(reader, "reader");
        final JsonValue value = require(object, name);
        try {
            return reader.read(value);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
    }

    /**
     * Converts one JSON value without checked exceptions.
     *
     * @param <T> result type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Reader<T> {

        /**
         * Converts one value or throws a stackless decode failure.
         *
         * @param value candidate JSON value
         * @return decoded value
         * @throws JsonDecodeException if the value has the wrong shape
         */
        @NotNull
        T read(@NotNull final JsonValue value);
    }
}
