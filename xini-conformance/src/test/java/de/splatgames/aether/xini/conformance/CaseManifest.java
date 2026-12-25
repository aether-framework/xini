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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonSyntaxException;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Describes the language subject, expected mark and snapshots of one directory-form case.
 *
 * @param level forced language level
 * @param profile INI loader profile
 * @param expectErrors whether at least one error is required
 * @param root plain root-file name inside the case directory
 * @param snapshots ordered non-empty snapshot kinds
 * @param host deterministic host settings
 * @param edits ordered changes applied before byte kinds are taken, empty when the case changes nothing
 * @param export export options by name in their canonical spelling, sorted by name, empty for the defaults
 * @param editor editor symbol sets in manifest order, each mapping symbol names to the setting values a client sends;
 * empty when the case configures no editor
 * @param format formatter options by name in their canonical spelling, sorted by name, empty for the defaults
 * @param access typed reads run in order on the loaded configuration, empty when the case reads nothing
 * @param cli command-line arguments run in a temporary copy of the case files, empty when the case runs no command
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CaseManifest(@NotNull XiniLevel level,
                    @NotNull XiniProfile profile,
                    boolean expectErrors,
                    @NotNull String root,
                    @NotNull @Unmodifiable List<String> snapshots,
                    @NotNull CaseHost host,
                    @NotNull @Unmodifiable List<Edit> edits,
                    @NotNull @Unmodifiable Map<String, String> export,
                    @NotNull @Unmodifiable Map<String, Map<String, String>> editor,
                    @NotNull @Unmodifiable Map<String, String> format,
                    @NotNull @Unmodifiable List<Access> access,
                    @NotNull @Unmodifiable List<String> cli) {

    /**
     * Shape of one portable lower-case snapshot kind.
     */
    private static final Pattern KIND = Pattern.compile("[a-z][a-z0-9-]*");

    /**
     * Manifest members accepted by the current directory-case harness.
     */
    private static final @Unmodifiable List<String> MEMBERS =
            List.of("access", "cli", "edits", "editor", "export", "expect", "format", "host", "level", "profile",
                    "root", "snapshots");

    /**
     * Getter names an access entry may call, each naming one typed getter of the facade, or one read of a function, a
     * script text or a lenient view.
     */
    static final @Unmodifiable List<String> GETTERS =
            List.of("bool", "call", "double", "duration", "enum", "function", "int", "lenient-int", "list", "long",
                    "script-text", "size", "snapshot-call", "string");

    /**
     * Largest number of typed reads or command-line arguments one case may name.
     */
    static final int MAX_STEPS = 64;

    /**
     * Largest number of edits one case may apply.
     */
    static final int MAX_EDITS = 64;

    /**
     * Members accepted in one edit object.
     */
    private static final @Unmodifiable List<String> EDIT_MEMBERS =
            List.of("bool", "decimal", "int", "int32", "quantity", "remove", "segments", "set", "string");

    /**
     * Edit members that carry the new value of a set.
     */
    private static final @Unmodifiable List<String> VALUE_MEMBERS =
            List.of("string", "int", "int32", "decimal", "bool", "quantity");

    /**
     * Export options by name with their accepted canonical values, in name order.
     */
    private static final @Unmodifiable Map<String, List<String>> EXPORT_OPTIONS = exportOptions();

    /**
     * Formatter options by name with their accepted canonical values, in name order.
     */
    private static final @Unmodifiable Map<String, List<String>> FORMAT_OPTIONS = Map.of(
            "addMarker", List.of("false", "true"),
            "indentBranches", List.of("false", "true"),
            "iniLevel", List.of("format", "keep"),
            "lineEnding", List.of("cr", "crlf", "lf", "preserve"),
            "quoteIncludePaths", List.of("false", "true"));

    /**
     * Shape of a symbol set name and of a symbol name of the editor member.
     */
    private static final Pattern EDITOR_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * Largest number of symbol sets one case may name.
     */
    static final int MAX_SYMBOL_SETS = 16;

    /**
     * Defensively freezes record components and rejects Java null values.
     *
     * @throws NullPointerException if a reference component or snapshot element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    CaseManifest {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(root, "root");
        snapshots = List.copyOf(Objects.requireNonNull(snapshots, "snapshots"));
        Objects.requireNonNull(host, "host");
        edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
        export = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(export, "export")));
        final Map<String, Map<String, String>> sets = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<String, String>> set : Objects.requireNonNull(editor, "editor").entrySet()) {
            sets.put(Objects.requireNonNull(set.getKey(), "editor set"),
                    Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(set.getValue(), "symbols"))));
        }
        editor = Collections.unmodifiableMap(sets);
        format = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(format, "format")));
        access = List.copyOf(Objects.requireNonNull(access, "access"));
        cli = List.copyOf(Objects.requireNonNull(cli, "cli"));
    }

    /**
     * Creates a manifest that neither reads typed values nor runs a command.
     *
     * @param level forced language level
     * @param profile INI loader profile
     * @param expectErrors whether at least one error is required
     * @param root plain root-file name inside the case directory
     * @param snapshots ordered non-empty snapshot kinds
     * @param host deterministic host settings
     * @param edits ordered changes applied before byte kinds are taken
     * @param export export options by name in their canonical spelling
     * @param editor editor symbol sets in manifest order
     * @param format formatter options by name in their canonical spelling
     * @throws NullPointerException if a reference argument or element is {@code null}
     */
    CaseManifest(@NotNull final XiniLevel level,
                 @NotNull final XiniProfile profile,
                 final boolean expectErrors,
                 @NotNull final String root,
                 @NotNull final List<String> snapshots,
                 @NotNull final CaseHost host,
                 @NotNull final List<Edit> edits,
                 @NotNull final Map<String, String> export,
                 @NotNull final Map<String, Map<String, String>> editor,
                 @NotNull final Map<String, String> format) {
        this(level, profile, expectErrors, root, snapshots, host, edits, export, editor, format, List.of(), List.of());
    }

    /**
     * Creates a manifest without editor symbol sets and with the default formatter options.
     *
     * @param level forced language level
     * @param profile INI loader profile
     * @param expectErrors whether at least one error is required
     * @param root plain root-file name inside the case directory
     * @param snapshots ordered non-empty snapshot kinds
     * @param host deterministic host settings
     * @param edits ordered changes applied before byte kinds are taken
     * @param export export options by name in their canonical spelling
     * @throws NullPointerException if a reference argument or element is {@code null}
     */
    CaseManifest(@NotNull final XiniLevel level,
                 @NotNull final XiniProfile profile,
                 final boolean expectErrors,
                 @NotNull final String root,
                 @NotNull final List<String> snapshots,
                 @NotNull final CaseHost host,
                 @NotNull final List<Edit> edits,
                 @NotNull final Map<String, String> export) {
        this(level, profile, expectErrors, root, snapshots, host, edits, export, Map.of(), Map.of());
    }

    /**
     * Creates a manifest with the default export options.
     *
     * @param level forced language level
     * @param profile INI loader profile
     * @param expectErrors whether at least one error is required
     * @param root plain root-file name inside the case directory
     * @param snapshots ordered non-empty snapshot kinds
     * @param host deterministic host settings
     * @param edits ordered changes applied before byte kinds are taken
     * @throws NullPointerException if a reference argument or element is {@code null}
     */
    CaseManifest(@NotNull final XiniLevel level,
                 @NotNull final XiniProfile profile,
                 final boolean expectErrors,
                 @NotNull final String root,
                 @NotNull final List<String> snapshots,
                 @NotNull final CaseHost host,
                 @NotNull final List<Edit> edits) {
        this(level, profile, expectErrors, root, snapshots, host, edits, Map.of());
    }

    /**
     * Creates a manifest that applies no edits.
     *
     * @param level forced language level
     * @param profile INI loader profile
     * @param expectErrors whether at least one error is required
     * @param root plain root-file name inside the case directory
     * @param snapshots ordered non-empty snapshot kinds
     * @param host deterministic host settings
     * @throws NullPointerException if a reference argument or snapshot element is {@code null}
     */
    CaseManifest(@NotNull final XiniLevel level,
                 @NotNull final XiniProfile profile,
                 final boolean expectErrors,
                 @NotNull final String root,
                 @NotNull final List<String> snapshots,
                 @NotNull final CaseHost host) {
        this(level, profile, expectErrors, root, snapshots, host, List.of());
    }

    /**
     * Creates a manifest with deterministic neutral host settings.
     *
     * @param level forced language level
     * @param profile INI loader profile
     * @param expectErrors whether at least one error is required
     * @param root plain root-file name inside the case directory
     * @param snapshots ordered non-empty snapshot kinds
     * @throws NullPointerException if a reference argument or snapshot element is {@code null}
     */
    CaseManifest(@NotNull final XiniLevel level,
                 @NotNull final XiniProfile profile,
                 final boolean expectErrors,
                 @NotNull final String root,
                 @NotNull final List<String> snapshots) {
        this(level, profile, expectErrors, root, snapshots, CaseHost.NONE);
    }

    /**
     * Names the members of the manifest that select what a case triggers, in the order the diagnostics group tries
     * them.
     *
     * @return the non-empty ones of {@code cli}, {@code edits}, {@code export} and {@code access}
     */
    @NotNull
    @Unmodifiable
    List<String> triggers() {
        final List<String> names = new ArrayList<>();
        if (!this.cli.isEmpty()) {
            names.add("cli");
        }
        if (!this.edits.isEmpty()) {
            names.add("edits");
        }
        if (!this.export.isEmpty()) {
            names.add("export");
        }
        if (!this.access.isEmpty()) {
            names.add("access");
        }
        return List.copyOf(names);
    }

    /**
     * Parses and validates a complete JSON case manifest.
     *
     * @param json complete manifest text
     * @param name case name prefixed to every validation failure
     * @return immutable validated manifest
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if JSON or a manifest member violates the fixed format
     */
    @NotNull
    static CaseManifest parse(@NotNull final String json, @NotNull final String name) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(name, "name");
        final JsonValue parsed;
        try {
            parsed = Json.parse(json);
        } catch (final JsonSyntaxException exception) {
            throw new IllegalArgumentException(
                    name + ": malformed manifest JSON: " + exception.getMessage(), exception);
        }
        if (!(parsed instanceof final JsonObject object)) {
            throw failure(name, "manifest must be a JSON object");
        }
        for (final String member : object.members().keySet()) {
            if (!MEMBERS.contains(member)) {
                throw failure(name, "unknown manifest member '" + member
                        + "' (known: " + String.join(", ", MEMBERS) + ")");
            }
        }
        final XiniLevel level = parseLevel(requiredString(object, "level", name), name);
        final XiniProfile profile = parseProfile(optionalString(object, "profile", "ini-1", name), name);
        final boolean expectErrors = parseExpectation(requiredString(object, "expect", name), name);
        final String defaultRoot = level == XiniLevel.INI ? "input.ini" : "input.xini";
        final String root = optionalString(object, "root", defaultRoot, name);
        validateRoot(root, name);
        final List<String> snapshots = parseSnapshots(object.find("snapshots"), name);
        final JsonValue hostValue = object.find("host");
        final CaseHost host = hostValue == null ? CaseHost.NONE : CaseHost.parse(hostValue, name);
        final JsonValue editsValue = object.find("edits");
        final List<Edit> edits = editsValue == null ? List.of() : parseEdits(editsValue, name);
        final JsonValue exportValue = object.find("export");
        final Map<String, String> export = exportValue == null ? Map.of() : parseExport(exportValue, name);
        final JsonValue editorValue = object.find("editor");
        final Map<String, Map<String, String>> editor = editorValue == null ? Map.of()
                : parseEditor(editorValue, name);
        final JsonValue formatValue = object.find("format");
        final Map<String, String> format = formatValue == null ? Map.of() : parseFormat(formatValue, name);
        final JsonValue accessValue = object.find("access");
        final List<Access> access = accessValue == null ? List.of() : parseAccess(accessValue, name);
        final JsonValue cliValue = object.find("cli");
        final List<String> cli = cliValue == null ? List.of() : parseCli(cliValue, name);
        return new CaseManifest(level, profile, expectErrors, root, snapshots, host, edits, export, editor, format,
                access, cli);
    }

    /**
     * Parses the typed reads of the {@code access} member.
     *
     * @param value access member
     * @param name case name
     * @return immutable reads in manifest order
     * @throws IllegalArgumentException if the member is not a non-empty array of at most {@value #MAX_STEPS} objects
     *                                  with exactly a known {@code get} and a non-empty {@code path}
     */
    @NotNull
    private static List<Access> parseAccess(@NotNull final JsonValue value, @NotNull final String name) {
        if (!(value instanceof final JsonArray array) || array.isEmpty() || array.size() > MAX_STEPS) {
            throw failure(name, "manifest member 'access' must be an array of 1 to " + MAX_STEPS + " objects");
        }
        final List<Access> reads = new ArrayList<>(array.size());
        for (final JsonValue element : array.elements()) {
            final String prefix = "access " + reads.size();
            if (!(element instanceof final JsonObject read) || read.members().size() != 2
                    || !(read.find("get") instanceof final JsonString getter)
                    || !(read.find("path") instanceof final JsonString path)) {
                throw failure(name, prefix + " must be an object with exactly 'get' and 'path'");
            }
            if (!GETTERS.contains(getter.value())) {
                throw failure(name, prefix + " member 'get' must be one of " + String.join(", ", GETTERS));
            }
            if (path.value().isEmpty()) {
                throw failure(name, prefix + " member 'path' must not be empty");
            }
            reads.add(new Access(getter.value(), path.value()));
        }
        return List.copyOf(reads);
    }

    /**
     * Parses the command-line arguments of the {@code cli} member.
     *
     * @param value cli member
     * @param name case name
     * @return immutable arguments in order
     * @throws IllegalArgumentException if the member is not a non-empty array of at most {@value #MAX_STEPS} strings
     */
    @NotNull
    private static List<String> parseCli(@NotNull final JsonValue value, @NotNull final String name) {
        final String shape = "manifest member 'cli' must be an array of 1 to " + MAX_STEPS + " strings";
        if (!(value instanceof final JsonArray array) || array.isEmpty() || array.size() > MAX_STEPS) {
            throw failure(name, shape);
        }
        final List<String> arguments = new ArrayList<>(array.size());
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonString argument)) {
                throw failure(name, shape);
            }
            arguments.add(argument.value());
        }
        return List.copyOf(arguments);
    }

    /**
     * Parses the editor symbol sets of a case.
     *
     * <p>The member holds exactly one member {@code symbols}, an object of named sets in the order they are run. Each
     * set maps symbol names to the string a client sends as setting value; an empty set is "nothing configured".
     *
     * @param value editor member
     * @param name case name
     * @return symbol sets in manifest order
     * @throws IllegalArgumentException if the member is malformed, names no set or more than 16, or a name or value
     * has the wrong shape
     */
    @NotNull
    private static Map<String, Map<String, String>> parseEditor(@NotNull final JsonValue value,
                                                                @NotNull final String name) {
        if (!(value instanceof final JsonObject object) || object.members().size() != 1
                || !(object.find("symbols") instanceof final JsonObject sets)) {
            throw failure(name, "manifest member 'editor' must be an object with the one member 'symbols'");
        }
        if (sets.members().isEmpty() || sets.members().size() > MAX_SYMBOL_SETS) {
            throw failure(name, "editor 'symbols' must name between 1 and " + MAX_SYMBOL_SETS + " sets");
        }
        final Map<String, Map<String, String>> result = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonValue> set : sets.members().entrySet()) {
            if (!EDITOR_NAME.matcher(set.getKey()).matches()
                    || !(set.getValue() instanceof final JsonObject symbols)) {
                throw failure(name, "editor symbol set '" + set.getKey() + "' must be a named object");
            }
            final Map<String, String> values = new TreeMap<>();
            for (final Map.Entry<String, JsonValue> symbol : symbols.members().entrySet()) {
                if (!EDITOR_NAME.matcher(symbol.getKey()).matches()
                        || !(symbol.getValue() instanceof final JsonString text)) {
                    throw failure(name, "editor symbol '" + symbol.getKey() + "' of set '" + set.getKey()
                            + "' must be a symbol name with a string value");
                }
                values.put(symbol.getKey(), text.value());
            }
            result.put(set.getKey(), values);
        }
        return result;
    }

    /**
     * Parses the formatter options of a case.
     *
     * <p>{@code indentBranches}, {@code addMarker} and {@code quoteIncludePaths} are JSON booleans; {@code lineEnding}
     * and {@code iniLevel} are strings. Values are kept in their canonical lower-case spelling.
     *
     * @param value format member
     * @param name case name
     * @return options by name
     * @throws IllegalArgumentException if the member is not an object, names an unknown option, or has a value outside
     * the option's set
     */
    @NotNull
    private static Map<String, String> parseFormat(@NotNull final JsonValue value, @NotNull final String name) {
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "manifest member 'format' must be an object");
        }
        final Map<String, String> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            final List<String> accepted = FORMAT_OPTIONS.get(member.getKey());
            if (accepted == null) {
                throw failure(name, "format has unknown option '" + member.getKey()
                        + "' (known: " + String.join(", ", new TreeMap<>(FORMAT_OPTIONS).keySet()) + ")");
            }
            final String text = switch (member.getValue()) {
                case final JsonBoolean bool -> Boolean.toString(bool.value());
                case final JsonString string -> string.value();
                default -> null;
            };
            final boolean booleanOption = accepted.contains("true");
            if (text == null || !accepted.contains(text)
                    || booleanOption != (member.getValue() instanceof JsonBoolean)) {
                throw failure(name, "format option '" + member.getKey() + "' must be one of "
                        + String.join(", ", accepted));
            }
            result.put(member.getKey(), text);
        }
        return result;
    }

    /**
     * Lists the export options with their accepted values.
     *
     * @return immutable options in name order
     */
    @NotNull
    @Unmodifiable
    private static Map<String, List<String>> exportOptions() {
        final Map<String, List<String>> options = new TreeMap<>();
        options.put("computed", List.of("evaluate", "omit", "source"));
        options.put("indent", List.of("0", "2"));
        options.put("order", List.of("sorted", "source"));
        options.put("origins", List.of("false", "true"));
        options.put("secrets", List.of("omit", "redact", "reveal"));
        options.put("volatile", List.of("current", "file"));
        return Collections.unmodifiableMap(options);
    }

    /**
     * Parses the export options of a case.
     *
     * <p>{@code indent} is a JSON number and {@code origins} a JSON boolean; every other option is a string. Values are
     * kept in their canonical spelling, so {@code indent} becomes {@code "0"} or {@code "2"}.
     *
     * @param value export member
     * @param name case name
     * @return options by name
     * @throws IllegalArgumentException if the member is not an object, names an unknown option, or has a value outside
     * the option's set
     */
    @NotNull
    private static Map<String, String> parseExport(@NotNull final JsonValue value, @NotNull final String name) {
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "manifest member 'export' must be an object");
        }
        final Map<String, String> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            final List<String> accepted = EXPORT_OPTIONS.get(member.getKey());
            if (accepted == null) {
                throw failure(name, "export has unknown option '" + member.getKey()
                        + "' (known: " + String.join(", ", EXPORT_OPTIONS.keySet()) + ")");
            }
            final String text = switch (member.getKey()) {
                case "indent" -> {
                    final Long exact = exactLong(member.getValue());
                    yield exact == null ? null : Long.toString(exact);
                }
                case "origins" -> member.getValue() instanceof final JsonBoolean bool
                        ? Boolean.toString(bool.value()) : null;
                default -> member.getValue() instanceof final JsonString string ? string.value() : null;
            };
            if (text == null || !accepted.contains(text)) {
                throw failure(name, "export option '" + member.getKey() + "' must be one of "
                        + String.join(", ", accepted));
            }
            result.put(member.getKey(), text);
        }
        return result;
    }

    /**
     * Reads one required string member.
     *
     * @param object manifest object
     * @param member member name
     * @param name case name
     * @return decoded string value
     * @throws IllegalArgumentException if the member is absent or not a string
     */
    @NotNull
    private static String requiredString(@NotNull final JsonObject object,
                                         @NotNull final String member,
                                         @NotNull final String name) {
        final JsonValue value = object.find(member);
        if (value == null) {
            throw failure(name, "missing required manifest member '" + member + "'");
        }
        return stringValue(value, member, name);
    }

    /**
     * Reads one optional string member or returns its default.
     *
     * @param object manifest object
     * @param member member name
     * @param fallback value used when the member is absent
     * @param name case name
     * @return decoded member or {@code fallback}
     * @throws IllegalArgumentException if a present member is not a string
     */
    @NotNull
    private static String optionalString(@NotNull final JsonObject object,
                                         @NotNull final String member,
                                         @NotNull final String fallback,
                                         @NotNull final String name) {
        final JsonValue value = object.find(member);
        return value == null ? fallback : stringValue(value, member, name);
    }

    /**
     * Requires one JSON string value.
     *
     * @param value member value
     * @param member member name
     * @param name case name
     * @return decoded string
     * @throws IllegalArgumentException if {@code value} is not a JSON string
     */
    @NotNull
    private static String stringValue(@NotNull final JsonValue value,
                                      @NotNull final String member,
                                      @NotNull final String name) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        throw failure(name, "manifest member '" + member + "' must be a string");
    }

    /**
     * Maps the case-sensitive language-level spelling.
     *
     * @param value manifest spelling
     * @param name case name
     * @return forced language level
     * @throws IllegalArgumentException if the spelling is unknown
     */
    @NotNull
    private static XiniLevel parseLevel(@NotNull final String value, @NotNull final String name) {
        return switch (value) {
            case "ini" -> XiniLevel.INI;
            case "xini" -> XiniLevel.XINI;
            default -> throw failure(name, "manifest member 'level' must be 'ini' or 'xini', not '" + value + "'");
        };
    }

    /**
     * Maps one stable loader-profile id.
     *
     * @param value manifest spelling
     * @param name case name
     * @return selected loader profile
     * @throws IllegalArgumentException if the id is unknown
     */
    @NotNull
    private static XiniProfile parseProfile(@NotNull final String value, @NotNull final String name) {
        for (final XiniProfile profile : XiniProfile.values()) {
            if (profile.id().equals(value)) {
                return profile;
            }
        }
        throw failure(name, "unknown manifest member 'profile' value '" + value + "'");
    }

    /**
     * Maps the required error expectation.
     *
     * @param value manifest spelling
     * @param name case name
     * @return {@code true} for {@code error}, otherwise {@code false}
     * @throws IllegalArgumentException if the spelling is unknown
     */
    private static boolean parseExpectation(@NotNull final String value, @NotNull final String name) {
        return switch (value) {
            case "ok" -> false;
            case "error" -> true;
            default -> throw failure(name, "manifest member 'expect' must be 'ok' or 'error', not '" + value + "'");
        };
    }

    /**
     * Parses the non-empty duplicate-free snapshot-kind array.
     *
     * @param value snapshots member, or {@code null} when absent
     * @param name case name
     * @return immutable kinds in manifest order
     * @throws IllegalArgumentException if the member is absent or malformed
     */
    @NotNull
    private static List<String> parseSnapshots(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            throw failure(name, "missing required manifest member 'snapshots'");
        }
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "manifest member 'snapshots' must be an array of strings");
        }
        if (array.isEmpty()) {
            throw failure(name, "manifest member 'snapshots' must not be empty");
        }
        final List<String> result = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonString string)) {
                throw failure(name, "manifest member 'snapshots' must contain only strings");
            }
            final String kind = string.value();
            if (!KIND.matcher(kind).matches()) {
                throw failure(name, "manifest member 'snapshots' has invalid kind '" + kind + "'");
            }
            if (!seen.add(kind)) {
                throw failure(name, "manifest member 'snapshots' repeats kind '" + kind + "'");
            }
            result.add(kind);
        }
        return List.copyOf(result);
    }

    /**
     * Parses the bounded array of edit objects.
     *
     * @param value edits member
     * @param name case name
     * @return immutable edits in manifest order
     * @throws IllegalArgumentException if the member or an edit is malformed
     */
    @NotNull
    private static List<Edit> parseEdits(@NotNull final JsonValue value, @NotNull final String name) {
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "manifest member 'edits' must be an array of objects");
        }
        if (array.size() > MAX_EDITS) {
            throw failure(name, "manifest member 'edits' has " + array.size() + " edits, more than " + MAX_EDITS);
        }
        final List<Edit> edits = new ArrayList<>(array.size());
        int index = 0;
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonObject edit)) {
                throw failure(name, "manifest member 'edits' must be an array of objects");
            }
            edits.add(parseEdit(edit, index, name));
            index++;
        }
        return List.copyOf(edits);
    }

    /**
     * Parses one edit: a set by dotted path or by segments with exactly one value, or a remove by dotted path.
     *
     * @param edit edit object
     * @param index zero-based position of the edit
     * @param name case name
     * @return validated edit
     * @throws IllegalArgumentException if the edit is malformed
     */
    @NotNull
    private static Edit parseEdit(@NotNull final JsonObject edit, final int index, @NotNull final String name) {
        final String prefix = "edit " + index;
        for (final String member : edit.members().keySet()) {
            if (!EDIT_MEMBERS.contains(member)) {
                throw failure(name, prefix + " has unknown member '" + member
                        + "' (known: " + String.join(", ", EDIT_MEMBERS) + ")");
            }
        }
        final int keys = (edit.find("set") == null ? 0 : 1) + (edit.find("segments") == null ? 0 : 1)
                + (edit.find("remove") == null ? 0 : 1);
        if (keys != 1) {
            throw failure(name, prefix + " must name its key by exactly one of 'set', 'segments' and 'remove'");
        }
        int values = 0;
        for (final String member : VALUE_MEMBERS) {
            values += edit.find(member) == null ? 0 : 1;
        }
        final JsonValue remove = edit.find("remove");
        if (remove != null) {
            if (values != 0) {
                throw failure(name, prefix + " 'remove' takes no value");
            }
            return new Edit(true, editString(remove, prefix, "remove", name), List.of(), null);
        }
        if (values != 1) {
            throw failure(name, prefix + " must give exactly one value of 'string', 'int', 'int32',"
                    + " 'decimal', 'bool' and 'quantity'");
        }
        final Object newValue = editValue(edit, prefix, name);
        final JsonValue set = edit.find("set");
        if (set != null) {
            return new Edit(false, editString(set, prefix, "set", name), List.of(), newValue);
        }
        return new Edit(false, null, editSegments(Objects.requireNonNull(edit.find("segments")), prefix, name),
                newValue);
    }

    /**
     * Reads the one value member of a set edit.
     *
     * @param edit edit object holding exactly one value member
     * @param prefix edit position used in failures
     * @param name case name
     * @return a {@link String}, {@link Long}, {@link Integer}, {@link BigDecimal}, {@link Boolean} or
     *         {@link Quantity}
     * @throws IllegalArgumentException if the value has the wrong JSON type or a decimal is not a number
     */
    @NotNull
    private static Object editValue(@NotNull final JsonObject edit,
                                    @NotNull final String prefix,
                                    @NotNull final String name) {
        final JsonValue string = edit.find("string");
        if (string != null) {
            return editString(string, prefix, "string", name);
        }
        final JsonValue integer = edit.find("int");
        if (integer != null) {
            final Long exact = exactLong(integer);
            if (exact == null) {
                throw failure(name, prefix + " member 'int' must be an integer of 64 bits");
            }
            return exact;
        }
        final JsonValue integer32 = edit.find("int32");
        if (integer32 != null) {
            final Long exact = exactLong(integer32);
            if (exact == null || exact < Integer.MIN_VALUE || exact > Integer.MAX_VALUE) {
                throw failure(name, prefix + " member 'int32' must be an integer of 32 bits");
            }
            return Integer.valueOf(exact.intValue());
        }
        final JsonValue decimal = edit.find("decimal");
        if (decimal != null) {
            try {
                return new BigDecimal(editString(decimal, prefix, "decimal", name));
            } catch (final NumberFormatException exception) {
                throw failure(name, prefix + " member 'decimal' must be the text of a decimal number");
            }
        }
        final JsonValue bool = edit.find("bool");
        if (bool != null) {
            if (!(bool instanceof final JsonBoolean flag)) {
                throw failure(name, prefix + " member 'bool' must be a boolean");
            }
            return flag.value();
        }
        final JsonValue quantity = Objects.requireNonNull(edit.find("quantity"));
        final String shape = prefix + " member 'quantity' must be an object with 'type' and 'count'";
        if (!(quantity instanceof final JsonObject object) || object.members().size() != 2
                || !(object.find("type") instanceof final JsonString type)) {
            throw failure(name, shape);
        }
        final JsonValue countValue = object.find("count");
        final Long count = countValue == null ? null : exactLong(countValue);
        if (count == null) {
            throw failure(name, shape);
        }
        return new Quantity(type.value(), count);
    }

    /**
     * Converts an integral JSON number that fits 64 bits.
     *
     * @param value candidate value
     * @return the exact value, or {@code null} when the value is not an integer of 64 bits
     */
    @Nullable
    private static Long exactLong(@NotNull final JsonValue value) {
        if (!(value instanceof final JsonNumber number) || !number.isIntegral()) {
            return null;
        }
        try {
            return number.longValueExact();
        } catch (final ArithmeticException exception) {
            return null;
        }
    }

    /**
     * Requires one string member of an edit.
     *
     * @param value member value
     * @param prefix edit position used in failures
     * @param member member name
     * @param name case name
     * @return decoded string
     * @throws IllegalArgumentException if the value is not a JSON string
     */
    @NotNull
    private static String editString(@NotNull final JsonValue value,
                                     @NotNull final String prefix,
                                     @NotNull final String member,
                                     @NotNull final String name) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        throw failure(name, prefix + " member '" + member + "' must be a string");
    }

    /**
     * Requires the non-empty string array of a set by segments.
     *
     * @param value segments member
     * @param prefix edit position used in failures
     * @param name case name
     * @return immutable segments in order
     * @throws IllegalArgumentException if the member is not a non-empty array of strings
     */
    @NotNull
    private static List<String> editSegments(@NotNull final JsonValue value,
                                             @NotNull final String prefix,
                                             @NotNull final String name) {
        final String shape = prefix + " member 'segments' must be a non-empty array of strings";
        if (!(value instanceof final JsonArray array) || array.isEmpty()) {
            throw failure(name, shape);
        }
        final List<String> segments = new ArrayList<>(array.size());
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonString string)) {
                throw failure(name, shape);
            }
            segments.add(string.value());
        }
        return List.copyOf(segments);
    }

    /**
     * Rejects roots that can escape or collide with harness files on every supported file system.
     *
     * @param root proposed root member
     * @param name case name
     * @throws IllegalArgumentException if the root is not a portable plain file name
     */
    private static void validateRoot(@NotNull final String root, @NotNull final String name) {
        if (root.isEmpty() || root.indexOf('/') >= 0 || root.indexOf('\\') >= 0 || root.indexOf(':') >= 0
                || root.indexOf('\0') >= 0 || root.equals(".") || root.equals("..")
                || ConformanceLayout.isExpectationName(root) || ConformanceLayout.isManifestName(root)) {
            throw failure(name, "manifest member 'root' is not a portable plain case file name: '" + root + "'");
        }
    }


    /**
     * Creates a consistently prefixed manifest validation failure.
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
     * Describes one change a case applies before its byte kinds are taken.
     *
     * <p>A dotted {@code path} names keys whose names hold neither dots nor blanks; {@code segments} name any other key
     * one segment at a time. Exactly one of the two is used: {@code path} is {@code null} when {@code segments} is not
     * empty.
     *
     * @param remove whether the key is removed rather than set
     * @param path dotted key path, or {@code null} for a set by segments
     * @param segments key path one segment at a time, empty for a dotted path
     * @param value new value of a set: a {@link String}, {@link Long}, {@link Integer}, {@link BigDecimal},
     *              {@link Boolean} or {@link Quantity};
     *              {@code null} for a remove
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Edit(boolean remove,
                @Nullable String path,
                @NotNull @Unmodifiable List<String> segments,
                @Nullable Object value) {

        /**
         * Freezes the segments and rejects an edit without a key.
         *
         * @throws NullPointerException if {@code segments} or one of its elements is {@code null}
         * @throws IllegalArgumentException if neither or both of {@code path} and {@code segments} name the key
         */
        @SuppressWarnings("RequireJavadocComplete")
        Edit {
            segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
            if ((path == null) == segments.isEmpty()) {
                throw new IllegalArgumentException("exactly one of path and segments names the key");
            }
        }
    }

    /**
     * Names one typed read of a diagnostics case.
     *
     * @param getter getter name, one of {@link #GETTERS}
     * @param path dotted key path passed to the getter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Access(@NotNull String getter, @NotNull String path) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Access {
            Objects.requireNonNull(getter, "getter");
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Gives the new value of a quantity key as its count in the base unit of a declared type.
     *
     * @param type quantity type name
     * @param count count in the base unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Quantity(@NotNull String type, long count) {

        /**
         * Rejects a missing type name.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Quantity {
            Objects.requireNonNull(type, "type");
        }
    }
}
