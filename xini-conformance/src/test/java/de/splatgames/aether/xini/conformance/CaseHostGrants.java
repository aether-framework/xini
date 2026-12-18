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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Parses the script grants of a manifest host object: {@code functions}, {@code clock}, {@code random},
 * {@code variables} and {@code writes}.
 *
 * <p>A host function is an object {@code {"name": "f", "params": ["int"], "result": "int"}}. Every type is written in
 * the canonical script spelling that {@link CheckType#name()} prints, so a case reads like the {@code extern fn} it
 * grants: a built-in name such as {@code int}, {@code List<T>}, {@code Map<string, T>}; a result is additionally
 * {@code ()} or {@code Result<T, E>} with {@code T} possibly {@code ()}. An alias such as {@code i32} is rejected so
 * that one signature has one spelling. A function may name its body with {@code "impl"}, one of {@link HostImpl}.
 * {@code variables} is an array of names, whose values the process gives, or an object of names and the values the
 * case pins. {@code writes} is {@code true} for every path, {@code false} for none, or an array of dotted path
 * prefixes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseHostGrants {

    /**
     * Members of one host-function object in lexical order.
     */
    private static final @Unmodifiable List<String> FUNCTION_MEMBERS = List.of("impl", "name", "params", "result");

    /**
     * Members every host-function object must have, in lexical order.
     */
    private static final @Unmodifiable List<String> REQUIRED_FUNCTION_MEMBERS = List.of("name", "params", "result");

    /**
     * Failure of a {@code variables} member of the wrong form.
     */
    private static final String VARIABLES_FORM =
            "host member 'variables' must be an array of strings or an object of strings";

    /**
     * Prefix of the canonical list spelling.
     */
    private static final String LIST = "List<";

    /**
     * Prefix of the canonical string-keyed map spelling.
     */
    private static final String MAP = "Map<string, ";

    /**
     * Prefix of the canonical result spelling.
     */
    private static final String RESULT = "Result<";

    /**
     * Canonical spelling of the unit type.
     */
    private static final String UNIT = "()";

    /**
     * Prevents instantiation of the parser.
     */
    private CaseHostGrants() {
    }

    /**
     * Builds the grants that the five script members of one host object describe.
     *
     * @param host validated host object whose member names are already known
     * @param name case name prefixed to every validation failure
     * @return grants, {@link HostGrants#NONE} when no member is present
     * @throws IllegalArgumentException if a member is malformed
     */
    @NotNull
    static HostGrants parse(@NotNull final JsonObject host, @NotNull final String name) {
        HostGrants grants = HostGrants.NONE.withFunctions(functions(host.find("functions"), name));
        if (flag(host.find("clock"), "clock", name)) {
            grants = grants.withClock();
        }
        if (flag(host.find("random"), "random", name)) {
            grants = grants.withRandom();
        }
        grants = grants.withVariables(variables(host.find("variables"), name));
        final JsonValue writes = host.find("writes");
        if (writes instanceof final JsonBoolean bool) {
            return bool.value() ? grants.withWrites() : grants;
        }
        if (writes == null) {
            return grants;
        }
        if (!(writes instanceof final JsonArray array)) {
            throw failure(name, "host member 'writes' must be a boolean or an array of path strings");
        }
        final List<XiniPath> prefixes = new ArrayList<>();
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonString string)) {
                throw failure(name, "host member 'writes' must contain only path strings");
            }
            final XiniPath path = XiniPath.tryParse(string.value());
            if (path == null) {
                throw failure(name, "host member 'writes' has an invalid path '" + string.value() + "'");
            }
            prefixes.add(path);
        }
        return grants.withWritesBelow(prefixes);
    }

    /**
     * Returns the write prefixes of the array form of {@code writes}.
     *
     * @param host validated host object whose grants {@link #parse} accepted
     * @return the prefixes in manifest order, empty for the boolean form and for an absent member
     */
    @NotNull
    @Unmodifiable
    static List<XiniPath> writePrefixes(@NotNull final JsonObject host) {
        if (!(host.find("writes") instanceof final JsonArray array)) {
            return List.of();
        }
        final List<XiniPath> prefixes = new ArrayList<>();
        for (final JsonValue element : array.elements()) {
            prefixes.add(XiniPath.parse(((JsonString) element).value()));
        }
        return List.copyOf(prefixes);
    }

    /**
     * Returns the bodies that the host functions of one host object name, by function name.
     *
     * @param host validated host object whose grants {@link #parse} accepted
     * @param name case name prefixed to every validation failure
     * @return bodies in name order, {@link HostImpl#FAIL} for a function without {@code impl}
     * @throws IllegalArgumentException if an {@code impl} is not a string or names no body of the catalog
     */
    @NotNull
    static SortedMap<String, HostImpl> impls(@NotNull final JsonObject host, @NotNull final String name) {
        final SortedMap<String, HostImpl> result = new TreeMap<>();
        if (!(host.find("functions") instanceof final JsonArray array)) {
            return result;
        }
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonObject function)) {
                throw failure(name, "host member 'functions' must be an array of objects");
            }
            final String functionName = string(function.find("name"), "name", name);
            final JsonValue impl = function.find("impl");
            if (impl == null) {
                result.put(functionName, HostImpl.FAIL);
                continue;
            }
            final HostImpl body = HostImpl.find(string(impl, "impl", name));
            if (body == null) {
                final List<String> known = new ArrayList<>();
                for (final HostImpl candidate : HostImpl.values()) {
                    known.add(candidate.spelling());
                }
                known.sort(String::compareTo);
                throw failure(name, "unknown host function impl '" + ((JsonString) impl).value() + "' (known: "
                        + String.join(", ", known) + ")");
            }
            result.put(functionName, body);
        }
        return result;
    }

    /**
     * Returns the variable values that the object form of {@code variables} pins.
     *
     * @param host validated host object whose grants {@link #parse} accepted
     * @return values by name, empty for the array form and for an absent member
     */
    @NotNull
    static SortedMap<String, String> environment(@NotNull final JsonObject host) {
        final SortedMap<String, String> result = new TreeMap<>();
        if (host.find("variables") instanceof final JsonObject object) {
            for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
                result.put(entry.getKey(), ((JsonString) entry.getValue()).value());
            }
        }
        return result;
    }

    /**
     * Parses one optional boolean capability member.
     *
     * @param value member value, or {@code null} when absent
     * @param member member name
     * @param name case name
     * @return the flag, {@code false} when absent
     * @throws IllegalArgumentException if a present member is not a boolean
     */
    private static boolean flag(@Nullable final JsonValue value,
                                @NotNull final String member,
                                @NotNull final String name) {
        if (value == null) {
            return false;
        }
        if (value instanceof final JsonBoolean bool) {
            return bool.value();
        }
        throw failure(name, "host member '" + member + "' must be a boolean");
    }

    /**
     * Parses the duplicate-free names of granted environment variables, from an array or from the keys of an object.
     *
     * @param value variables member, or {@code null} when absent
     * @param name case name
     * @return names in natural order
     * @throws IllegalArgumentException if the member, an element or a name is malformed
     */
    @NotNull
    private static List<String> variables(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return List.of();
        }
        final List<String> names = new ArrayList<>();
        if (value instanceof final JsonObject object) {
            for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
                if (!(entry.getValue() instanceof JsonString)) {
                    throw failure(name, VARIABLES_FORM);
                }
                names.add(entry.getKey());
            }
        } else if (value instanceof final JsonArray array) {
            for (final JsonValue element : array.elements()) {
                if (!(element instanceof final JsonString string)) {
                    throw failure(name, VARIABLES_FORM);
                }
                names.add(string.value());
            }
        } else {
            throw failure(name, VARIABLES_FORM);
        }
        final TreeSet<String> result = new TreeSet<>();
        for (final String variable : names) {
            if (variable.isEmpty() || variable.indexOf('=') >= 0 || variable.indexOf('\0') >= 0) {
                throw failure(name, "host member 'variables' has an invalid name '" + variable + "'");
            }
            if (!result.add(variable)) {
                throw failure(name, "host member 'variables' repeats '" + variable + "'");
            }
        }
        return List.copyOf(result);
    }

    /**
     * Parses the ordered host-function signatures.
     *
     * @param value functions member, or {@code null} when absent
     * @param name case name
     * @return the signatures, empty when absent
     * @throws IllegalArgumentException if the member, a function or a name is malformed, or a name repeats
     */
    @NotNull
    private static HostSignatures functions(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return HostSignatures.of(List.of());
        }
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "host member 'functions' must be an array of objects");
        }
        final List<HostSignature> signatures = new ArrayList<>();
        for (final JsonValue element : array.elements()) {
            signatures.add(function(element, name));
        }
        try {
            return HostSignatures.of(signatures);
        } catch (final IllegalArgumentException exception) {
            throw failure(name, "host member 'functions': " + exception.getMessage(), exception);
        }
    }

    /**
     * Parses one host-function object.
     *
     * @param value array element
     * @param name case name
     * @return validated signature
     * @throws IllegalArgumentException if the object, its members or its types are malformed
     */
    @NotNull
    private static HostSignature function(@NotNull final JsonValue value, @NotNull final String name) {
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "host member 'functions' must be an array of objects");
        }
        for (final String member : object.members().keySet()) {
            if (!FUNCTION_MEMBERS.contains(member)) {
                throw failure(name, "unknown host function member '" + member + "' (known: "
                        + String.join(", ", FUNCTION_MEMBERS) + ")");
            }
        }
        for (final String member : REQUIRED_FUNCTION_MEMBERS) {
            if (object.find(member) == null) {
                throw failure(name, "a host function is missing '" + member + "'");
            }
        }
        final String functionName = string(object.find("name"), "name", name);
        if (!(object.find("params") instanceof final JsonArray params)) {
            throw failure(name, "host function member 'params' must be an array of strings");
        }
        final List<XiniType> parameters = new ArrayList<>();
        for (final JsonValue parameter : params.elements()) {
            parameters.add(type(string(parameter, "params", name), name));
        }
        final FunctionResultType result = result(string(object.find("result"), "result", name), name);
        try {
            return HostSignature.of(functionName, result, parameters.toArray(XiniType[]::new));
        } catch (final IllegalArgumentException exception) {
            throw failure(name, "host function '" + functionName + "': " + exception.getMessage(), exception);
        }
    }

    /**
     * Parses one result spelling.
     *
     * @param text canonical result spelling
     * @param name case name
     * @return result shape
     * @throws IllegalArgumentException if the spelling names no result or is not canonical
     */
    @NotNull
    private static FunctionResultType result(@NotNull final String text, @NotNull final String name) {
        final FunctionResultType result;
        if (text.equals(UNIT)) {
            result = FunctionResultType.unit();
        } else if (text.startsWith(RESULT) && text.endsWith(">")) {
            final String inner = text.substring(RESULT.length(), text.length() - 1);
            final int comma = inner.lastIndexOf(", ");
            if (comma < 0) {
                throw failure(name, "host function result '" + text + "' must be Result<T, E>");
            }
            final String success = inner.substring(0, comma);
            final XiniType error = type(inner.substring(comma + 2), name);
            try {
                result = success.equals(UNIT) ? FunctionResultType.unitResultOf(error)
                        : FunctionResultType.resultOf(type(success, name), error);
            } catch (final IllegalArgumentException exception) {
                throw failure(name, "host function result '" + text + "': " + exception.getMessage(), exception);
            }
        } else {
            try {
                result = FunctionResultType.of(type(text, name));
            } catch (final IllegalArgumentException exception) {
                throw failure(name, "host function result '" + text + "': " + exception.getMessage(), exception);
            }
        }
        if (!result.name().equals(text)) {
            throw failure(name, "host function result '" + text + "' is not the canonical spelling '"
                    + result.name() + "'");
        }
        return result;
    }

    /**
     * Parses one key type spelling without recursion: list and map wrappers are peeled from the outside, the
     * built-in name in the middle is looked up, and the wrappers are applied again from the inside.
     *
     * @param text canonical type spelling
     * @param name case name
     * @return key type
     * @throws IllegalArgumentException if the spelling names no type or is not canonical
     */
    @NotNull
    private static XiniType type(@NotNull final String text, @NotNull final String name) {
        final List<Boolean> wrappers = new ArrayList<>();
        String rest = text;
        while (rest.endsWith(">") && wrappers.size() <= XiniType.MAX_DEPTH) {
            if (rest.startsWith(LIST)) {
                wrappers.add(Boolean.TRUE);
                rest = rest.substring(LIST.length(), rest.length() - 1);
            } else if (rest.startsWith(MAP)) {
                wrappers.add(Boolean.FALSE);
                rest = rest.substring(MAP.length(), rest.length() - 1);
            } else {
                break;
            }
        }
        final XiniType core = XiniType.builtIn(rest);
        if (core == null) {
            throw failure(name, "unknown type '" + text + "'");
        }
        XiniType result = core;
        try {
            for (int index = wrappers.size() - 1; index >= 0; index--) {
                result = wrappers.get(index) ? XiniType.listOf(result) : XiniType.mapOf(result);
            }
        } catch (final IllegalArgumentException exception) {
            throw failure(name, "type '" + text + "': " + exception.getMessage(), exception);
        }
        final String canonical = CheckType.of(result).name();
        if (!canonical.equals(text)) {
            throw failure(name, "type '" + text + "' is not the canonical spelling '" + canonical + "'");
        }
        return result;
    }

    /**
     * Requires one string value.
     *
     * @param value JSON value, or {@code null}
     * @param member member name for the failure
     * @param name case name
     * @return decoded string
     * @throws IllegalArgumentException if the value is not a string
     */
    @NotNull
    private static String string(@Nullable final JsonValue value,
                                 @NotNull final String member,
                                 @NotNull final String name) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        throw failure(name, "host function member '" + member + "' must be a string");
    }

    /**
     * Creates a consistently prefixed validation failure.
     *
     * @param name case name
     * @param detail failure detail
     * @return new validation exception
     */
    @NotNull
    private static IllegalArgumentException failure(@NotNull final String name, @NotNull final String detail) {
        return new IllegalArgumentException(name + ": " + detail);
    }

    /**
     * Creates a consistently prefixed validation failure with its cause.
     *
     * @param name case name
     * @param detail failure detail
     * @param cause validation cause
     * @return new validation exception
     */
    @NotNull
    private static IllegalArgumentException failure(@NotNull final String name,
                                                     @NotNull final String detail,
                                                     @NotNull final Throwable cause) {
        return new IllegalArgumentException(name + ": " + detail, cause);
    }
}
