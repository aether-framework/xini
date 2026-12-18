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
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Describes deterministic host settings supplied by one directory-form case.
 *
 * @param ceiling script-mode ceiling granted by the host
 * @param markerRequired whether extension-selected XINI files require a marker
 * @param forcedLevel forced root language level, or {@code null} for automatic detection
 * @param iniSectionSeparator INI section-name separator, or the no-separator sentinel
 * @param symbols host-defined symbol values in natural name order
 * @param overridable names that files may replace in natural name order
 * @param platform pinned platform built-ins
 * @param grants host functions and capabilities granted to the scripts of the load
 * @param execution limits, calls, steps and host-function bodies of the runs of the case
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CaseHost(@NotNull ScriptCeiling ceiling,
                boolean markerRequired,
                @Nullable XiniLevel forcedLevel,
                @Range(from = -1, to = Character.MAX_CODE_POINT) int iniSectionSeparator,
                @NotNull @Unmodifiable SortedMap<String, SymbolValue> symbols,
                @NotNull @Unmodifiable SortedSet<String> overridable,
                @NotNull Platform platform,
                @NotNull HostGrants grants,
                @NotNull Execution execution) {

    /**
     * Host members accepted by the shared manifest object in lexical order.
     */
    private static final @Unmodifiable List<String> MEMBERS = List.of(
            "calls", "ceiling", "clock", "forcedLevel", "functions", "iniSectionSeparator", "limits", "markerRequired",
            "overridable", "platform", "random", "sequence", "symbols", "variables", "writes");

    /**
     * Members of the {@code limits} object in lexical order.
     */
    private static final @Unmodifiable List<String> LIMIT_MEMBERS = List.of(
            "allocation", "conditionNesting", "conditionalNesting", "deadlineMillis", "depth", "errors", "fileBytes",
            "files", "headerSymbols", "includeDepth", "includeRequests", "keys", "length", "loadSteps", "modeDepth",
            "nesting", "parserFuel", "pathDepth", "repeatedErrors", "steps", "tokens", "totalBytes");

    /**
     * Members of one {@code calls} object in lexical order.
     */
    private static final @Unmodifiable List<String> CALL_MEMBERS = List.of("arguments", "function");

    /**
     * Deepest nesting of list arguments in one call.
     */
    private static final int MAX_ARGUMENT_DEPTH = 8;

    /**
     * Instant of the clock that a case host grants.
     */
    private static final Instant CLOCK = Instant.parse("2026-01-01T00:00:00Z");

    /**
     * Seed of the random numbers that a case host grants.
     */
    private static final long SEED = 42L;

    /**
     * Pinned host defaults used when a manifest has no host member.
     */
    static final CaseHost NONE = new CaseHost(
            ScriptCeiling.silent(), false, null, XiniLoadOptions.NO_INI_SECTION_SEPARATOR,
            Collections.emptySortedMap(), Collections.emptySortedSet(), Platform.DEFAULT, HostGrants.NONE,
            Execution.DEFAULT);

    /**
     * Defensively freezes host collections and validates direct constructions.
     *
     * @throws NullPointerException if a required component, symbol name, symbol value or overridable name is
     *                              {@code null}
     * @throws IllegalArgumentException if a symbol name, overridable name or INI separator is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    CaseHost {
        Objects.requireNonNull(ceiling, "ceiling");
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(overridable, "overridable");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(grants, "grants");
        Objects.requireNonNull(execution, "execution");
        if (iniSectionSeparator != XiniLoadOptions.NO_INI_SECTION_SEPARATOR
                && !isVisibleSeparator(iniSectionSeparator)) {
            throw new IllegalArgumentException("iniSectionSeparator must be a visible Unicode scalar value");
        }
        final SortedMap<String, SymbolValue> symbolCopy = new TreeMap<>();
        for (final Map.Entry<String, SymbolValue> entry : symbols.entrySet()) {
            final String symbolName = Objects.requireNonNull(entry.getKey(), "symbols key");
            if (!XiniSymbols.isValidName(symbolName)) {
                throw new IllegalArgumentException("invalid symbol name: " + symbolName);
            }
            symbolCopy.put(symbolName, Objects.requireNonNull(entry.getValue(), "symbols value"));
        }
        final SortedSet<String> overridableCopy = new TreeSet<>();
        for (final String overridableName : overridable) {
            final String checked = Objects.requireNonNull(overridableName, "overridable element");
            if (!XiniSymbols.isValidName(checked)) {
                throw new IllegalArgumentException("invalid overridable symbol name: " + checked);
            }
            overridableCopy.add(checked);
        }
        symbols = Collections.unmodifiableSortedMap(symbolCopy);
        overridable = Collections.unmodifiableSortedSet(overridableCopy);
    }

    /**
     * Creates host settings whose runs use the default limits, make no calls and read in the default order.
     *
     * @param ceiling script-mode ceiling granted by the host
     * @param markerRequired whether extension-selected XINI files require a marker
     * @param forcedLevel forced root language level, or {@code null} for automatic detection
     * @param iniSectionSeparator INI section-name separator, or the no-separator sentinel
     * @param symbols host-defined symbol values
     * @param overridable names that files may replace
     * @param platform pinned platform built-ins
     * @param grants host functions and capabilities granted to the scripts of the load
     * @throws NullPointerException if a component, symbol name, symbol value or overridable name is {@code null}
     * @throws IllegalArgumentException if a symbol name, overridable name or INI separator is invalid
     */
    CaseHost(@NotNull final ScriptCeiling ceiling,
             final boolean markerRequired,
             @Nullable final XiniLevel forcedLevel,
             @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator,
             @NotNull final SortedMap<String, SymbolValue> symbols,
             @NotNull final SortedSet<String> overridable,
             @NotNull final Platform platform,
             @NotNull final HostGrants grants) {
        this(ceiling, markerRequired, forcedLevel, iniSectionSeparator, symbols, overridable, platform, grants,
                Execution.DEFAULT);
    }

    /**
     * Creates host settings without conditional symbols, explicit platform facts or script grants.
     *
     * @param ceiling script-mode ceiling granted by the host
     * @param markerRequired whether extension-selected XINI files require a marker
     * @param forcedLevel forced root language level, or {@code null} for automatic detection
     * @param iniSectionSeparator INI section-name separator, or the no-separator sentinel
     * @throws NullPointerException if {@code ceiling} is {@code null}
     * @throws IllegalArgumentException if {@code iniSectionSeparator} is invalid
     */
    CaseHost(@NotNull final ScriptCeiling ceiling,
             final boolean markerRequired,
             @Nullable final XiniLevel forcedLevel,
             @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator) {
        this(ceiling, markerRequired, forcedLevel, iniSectionSeparator,
                Collections.emptySortedMap(), Collections.emptySortedSet(), Platform.DEFAULT, HostGrants.NONE,
                Execution.DEFAULT);
    }

    /**
     * Parses and validates one manifest host object.
     *
     * @param value JSON host value
     * @param name case name prefixed to every validation failure
     * @return immutable validated host settings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the host value or one of its members is malformed
     */
    @NotNull
    static CaseHost parse(@NotNull final JsonValue value, @NotNull final String name) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(name, "name");
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "manifest member 'host' must be an object");
        }
        for (final String member : object.members().keySet()) {
            if (!MEMBERS.contains(member)) {
                throw failure(name, "unknown host member '" + member + "' (known: "
                        + String.join(", ", MEMBERS) + ")");
            }
        }
        final ScriptCeiling ceiling = parseCeiling(object.find("ceiling"), name);
        final boolean markerRequired = parseMarkerRequired(object.find("markerRequired"), name);
        final XiniLevel forcedLevel = parseForcedLevel(object.find("forcedLevel"), name);
        final int separator = parseIniSectionSeparator(object.find("iniSectionSeparator"), name);
        final SortedMap<String, SymbolValue> symbols = parseSymbols(object.find("symbols"), name);
        final SortedSet<String> overridable = parseOverridable(object.find("overridable"), name);
        final Platform platform = parsePlatform(object.find("platform"), name);
        final HostGrants grants = CaseHostGrants.parse(object, name);
        final Execution execution = new Execution(parseLimits(object.find("limits"), name),
                parseCalls(object.find("calls"), name), parseSequence(object.find("sequence"), name),
                CaseHostGrants.impls(object, name), CaseHostGrants.environment(object),
                object.find("writes") instanceof final JsonBoolean all && all.value(),
                CaseHostGrants.writePrefixes(object));
        return new CaseHost(ceiling, markerRequired, forcedLevel, separator, symbols, overridable, platform, grants,
                execution);
    }

    /**
     * Builds the pinned symbol table represented by these host settings.
     *
     * @return new immutable symbol table independent of the running machine
     * @throws AssertionError if the model's fluent builder violates its return-value contract
     */
    @NotNull
    XiniSymbols toSymbols() {
        final XiniSymbols.Builder builder = XiniSymbols.builder()
                .platform(this.platform.osName(), this.platform.osArch(), this.platform.javaFeature());
        for (final Map.Entry<String, SymbolValue> entry : this.symbols.entrySet()) {
            if (builder.define(entry.getKey(), entry.getValue()) != builder) {
                throw new AssertionError("symbol builder did not return itself");
            }
        }
        for (final String name : this.overridable) {
            if (builder.overridable(name) != builder) {
                throw new AssertionError("symbol builder did not return itself");
            }
        }
        return builder.build();
    }

    /**
     * Applies every host-controlled option to a configured case load.
     *
     * @param base load options carrying the case resources and profile
     * @return immutable options with all declared host settings
     * @throws NullPointerException if {@code base} is {@code null}
     */
    @NotNull
    XiniLoadOptions apply(@NotNull final XiniLoadOptions base) {
        final XiniLoadOptions basic = Objects.requireNonNull(base, "base")
                .withSymbols(this.toSymbols())
                .withScriptCeiling(this.ceiling)
                .withMarkerRequired(this.markerRequired);
        final XiniLoadOptions withLevel = this.forcedLevel == null ? basic : basic.withForcedLevel(this.forcedLevel);
        return this.iniSectionSeparator == XiniLoadOptions.NO_INI_SECTION_SEPARATOR
                ? withLevel.withoutIniSectionSeparator()
                : withLevel.withIniSectionSeparator(this.iniSectionSeparator);
    }

    /**
     * Returns the limits every script run of the case carries.
     *
     * @return the limits of the member {@code limits}, the defaults of the runtime where it is silent
     */
    @NotNull
    ScriptLimits limits() {
        return this.execution.limits().script();
    }

    /**
     * Returns the complete facade limits of the case: syntax, load, report and script limits.
     *
     * @return the limits of the member {@code limits}, the facade defaults where it is silent
     */
    @NotNull
    XiniLimits xiniLimits() {
        return this.execution.limits();
    }

    /**
     * Returns the function calls that a {@code results} snapshot makes after the keys.
     *
     * @return calls in manifest order
     */
    @NotNull
    @Unmodifiable
    List<HostCallSpec> calls() {
        return this.execution.calls();
    }

    /**
     * Returns the steps of a {@code memo} snapshot.
     *
     * @return steps in manifest order, empty for the default steps
     */
    @NotNull
    @Unmodifiable
    List<MemoStep> sequence() {
        return this.execution.sequence();
    }

    /**
     * Returns a new policy that grants the runtime what the case host grants the script check.
     *
     * <p>Every host function runs the body its {@code impl} names; the clock stands at 2026-01-01T00:00:00Z and the
     * random numbers start at the seed 42; variables have the values of the object form, or those of the process for
     * the array form. The write grants are those of {@link #grants()}: every key for {@code "writes": true}, the
     * listed prefixes for the array form. Each call gives new bodies, so a counting function starts at one in every
     * run.
     *
     * @return the policy, or {@code null} when the case grants nothing
     */
    @Nullable
    ScriptPolicy policy() {
        if (this.grants.equals(HostGrants.NONE)) {
            return null;
        }
        ScriptPolicy.Builder builder = ScriptPolicy.allow();
        for (final HostSignature signature : this.grants.functions().all()) {
            builder = builder.function(signature,
                    this.execution.impls().getOrDefault(signature.name(), HostImpl.FAIL).create());
        }
        if (this.grants.grantsClock()) {
            builder = builder.clock(Clock.fixed(CLOCK, ZoneOffset.UTC));
        }
        if (this.grants.grantsRandom()) {
            builder = builder.random(SEED);
        }
        if (!this.execution.environment().isEmpty()) {
            builder = builder.environment(this.execution.environment());
        } else if (!this.grants.variables().isEmpty()) {
            builder = builder.environment(this.grants.variables());
        }
        if (this.execution.allWrites()) {
            builder = builder.allowWrites();
        }
        for (final XiniPath prefix : this.execution.writePrefixes()) {
            builder = builder.allowWritesBelow(prefix.toString());
        }
        return builder.build();
    }

    /**
     * Returns a summary that never renders host symbol values.
     *
     * @return value-free host summary
     */
    @NotNull
    @Override
    public String toString() {
        return "CaseHost[" + this.symbols.size() + " symbols, " + this.overridable.size()
                + " grants, platform=" + this.platform + ", ceiling=" + this.ceiling.fallback().keyword()
                + ", scripts=" + this.grants + ']';
    }

    /**
     * Parses the limits of the case, each member replacing one facade default.
     *
     * @param value limits member, or {@code null} when absent
     * @param name case name
     * @return the limits
     * @throws IllegalArgumentException if the member is not an object, a member is unknown, not an integer or out of
     *                                  the range of its limit
     */
    @NotNull
    private static XiniLimits parseLimits(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return XiniLimits.defaults();
        }
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "host member 'limits' must be an object");
        }
        XiniLimits limits = XiniLimits.defaults();
        for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
            final String member = entry.getKey();
            if (!LIMIT_MEMBERS.contains(member)) {
                throw failure(name, "unknown host limit member '" + member + "' (known: "
                        + String.join(", ", LIMIT_MEMBERS) + ")");
            }
            if (!(entry.getValue() instanceof final JsonNumber number) || !number.isIntegral()) {
                throw failure(name, "host limit '" + member + "' must be an integer");
            }
            try {
                limits = withLimit(limits, member, number.longValueExact());
            } catch (final ArithmeticException | IllegalArgumentException exception) {
                throw failure(name, "host limit '" + member + "' is out of range: " + exception.getMessage(),
                        exception);
            }
        }
        return limits;
    }

    /**
     * Replaces one limit of a facade limit set.
     *
     * @param limits limits before the change
     * @param member known member of the {@code limits} object
     * @param limit new value of the limit
     * @return the changed limits
     * @throws ArithmeticException if an {@code int} limit does not fit an {@code int}
     * @throws IllegalArgumentException if the value is outside the range of the limit
     */
    @NotNull
    private static XiniLimits withLimit(@NotNull final XiniLimits limits,
                                        @NotNull final String member,
                                        final long limit) {
        final ScriptLimits script = limits.script();
        final SyntaxLimits syntax = limits.syntax();
        final LoadLimits load = limits.load();
        return switch (member) {
            case "steps" -> limits.withScript(script.withMaxSteps(limit));
            case "depth" -> limits.withScript(script.withMaxCallDepth(Math.toIntExact(limit)));
            case "allocation" -> limits.withScript(script.withMaxAllocationUnits(limit));
            case "length" -> limits.withScript(script.withMaxLength(Math.toIntExact(limit)));
            case "deadlineMillis" -> limits.withScript(script.withDeadline(Duration.ofMillis(limit)));
            case "tokens" -> limits.withSyntax(syntax.withMaxTokens(Math.toIntExact(limit)));
            case "modeDepth" -> limits.withSyntax(syntax.withMaxModeDepth(Math.toIntExact(limit)));
            case "nesting" -> limits.withSyntax(syntax.withMaxNesting(Math.toIntExact(limit)));
            case "parserFuel" -> limits.withSyntax(syntax.withMaxParserFuel(Math.toIntExact(limit)));
            case "repeatedErrors" -> limits.withSyntax(syntax.withMaxRepeatedErrors(Math.toIntExact(limit)));
            case "conditionalNesting" -> limits.withSyntax(syntax.withMaxConditionalNesting(Math.toIntExact(limit)));
            case "conditionNesting" -> limits.withSyntax(syntax.withMaxConditionNesting(Math.toIntExact(limit)));
            case "pathDepth" -> limits.withSyntax(syntax.withMaxPathDepth(Math.toIntExact(limit)));
            case "includeDepth" -> limits.withLoad(load.withMaxIncludeDepth(Math.toIntExact(limit)));
            case "files" -> limits.withLoad(load.withMaxFiles(Math.toIntExact(limit)));
            case "fileBytes" -> limits.withLoad(load.withMaxFileBytes(Math.toIntExact(limit)));
            case "totalBytes" -> limits.withLoad(load.withMaxTotalBytes(limit));
            case "keys" -> limits.withLoad(load.withMaxKeys(Math.toIntExact(limit)));
            case "headerSymbols" -> limits.withLoad(load.withMaxHeaderSymbols(Math.toIntExact(limit)));
            case "includeRequests" -> limits.withLoad(load.withMaxIncludeRequests(Math.toIntExact(limit)));
            case "loadSteps" -> limits.withLoad(load.withMaxLoadSteps(limit));
            case "errors" -> limits.withMaxErrors(Math.toIntExact(limit));
            default -> throw new IllegalArgumentException("unknown limit " + member);
        };
    }

    /**
     * Parses the function calls of a {@code results} snapshot.
     *
     * @param value calls member, or {@code null} when absent
     * @param name case name
     * @return calls in manifest order
     * @throws IllegalArgumentException if the member, a call, its path or an argument is malformed
     */
    @NotNull
    private static List<HostCallSpec> parseCalls(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "host member 'calls' must be an array of objects");
        }
        final List<HostCallSpec> calls = new ArrayList<>();
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonObject call)) {
                throw failure(name, "host member 'calls' must be an array of objects");
            }
            for (final String member : call.members().keySet()) {
                if (!CALL_MEMBERS.contains(member)) {
                    throw failure(name, "unknown host call member '" + member + "' (known: "
                            + String.join(", ", CALL_MEMBERS) + ")");
                }
            }
            for (final String member : CALL_MEMBERS) {
                if (call.find(member) == null) {
                    throw failure(name, "a host call is missing '" + member + "'");
                }
            }
            if (!(call.find("function") instanceof final JsonString function)) {
                throw failure(name, "host call member 'function' must be a string");
            }
            final XiniPath path = XiniPath.tryParse(function.value());
            if (path == null) {
                throw failure(name, "host call has an invalid function path '" + function.value() + "'");
            }
            if (!(call.find("arguments") instanceof final JsonArray arguments)) {
                throw failure(name, "host call member 'arguments' must be an array");
            }
            final List<XiniValue> values = new ArrayList<>();
            for (final JsonValue argument : arguments.elements()) {
                values.add(parseArgument(argument, 0, name));
            }
            calls.add(new HostCallSpec(path, values));
        }
        return List.copyOf(calls);
    }

    /**
     * Converts one call argument; an array becomes a list of at most eight levels.
     *
     * @param value JSON argument
     * @param depth number of arrays around the argument
     * @param name case name
     * @return the argument value
     * @throws IllegalArgumentException if the argument has no value form, nests too deep or mixes element types
     */
    @NotNull
    private static XiniValue parseArgument(@NotNull final JsonValue value, final int depth,
                                           @NotNull final String name) {
        if (value instanceof final JsonNumber number && number.isIntegral()) {
            try {
                return XiniValue.of(number.longValueExact());
            } catch (final ArithmeticException exception) {
                throw failure(name, "host call argument must be an integer within long", exception);
            }
        }
        if (value instanceof final JsonString string) {
            try {
                return XiniValue.of(string.value());
            } catch (final IllegalArgumentException exception) {
                throw failure(name, "host call argument must be a well-formed string", exception);
            }
        }
        if (value instanceof final JsonBoolean bool) {
            return XiniValue.of(bool.value());
        }
        if (value instanceof final JsonArray array && depth < MAX_ARGUMENT_DEPTH) {
            final List<XiniValue> elements = new ArrayList<>();
            for (final JsonValue element : array.elements()) {
                elements.add(parseArgument(element, depth + 1, name));
            }
            try {
                return XiniValue.of(elements);
            } catch (final IllegalArgumentException exception) {
                throw failure(name, "host call argument list: " + exception.getMessage(), exception);
            }
        }
        throw failure(name, "host call argument must be an integer, a string, a boolean or an array of at most "
                + MAX_ARGUMENT_DEPTH + " levels");
    }

    /**
     * Parses the steps of a {@code memo} snapshot: {@code "read <path>"} or {@code {"replace": {...}}}.
     *
     * @param value sequence member, or {@code null} when absent
     * @param name case name
     * @return steps in manifest order
     * @throws IllegalArgumentException if the member or a step is malformed
     */
    @NotNull
    private static List<MemoStep> parseSequence(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "host member 'sequence' must be an array");
        }
        final List<MemoStep> steps = new ArrayList<>();
        for (final JsonValue element : array.elements()) {
            if (element instanceof final JsonString string) {
                final String text = string.value();
                final XiniPath path = text.startsWith("read ") ? XiniPath.tryParse(text.substring(5)) : null;
                if (path == null) {
                    throw failure(name, "host sequence step '" + text + "' must be 'read <path>'");
                }
                steps.add(new MemoStep.Read(path));
            } else if (element instanceof final JsonObject object && object.members().size() == 1
                    && object.find("replace") != null) {
                if (!(object.find("replace") instanceof final JsonObject replace)) {
                    throw failure(name, "host sequence 'replace' must be an object of file names");
                }
                if (replace.members().isEmpty()) {
                    throw failure(name, "host sequence 'replace' must not be empty");
                }
                final Map<String, String> files = new TreeMap<>();
                for (final Map.Entry<String, JsonValue> entry : replace.members().entrySet()) {
                    if (!(entry.getValue() instanceof final JsonString file)) {
                        throw failure(name, "host sequence 'replace' must be an object of file names");
                    }
                    files.put(entry.getKey(), file.value());
                }
                steps.add(new MemoStep.Next(files));
            } else {
                throw failure(name, "host sequence step must be a string or a replace object");
            }
        }
        return List.copyOf(steps);
    }

    /**
     * Parses host-defined symbol values in deterministic name order.
     *
     * @param value symbols member, or {@code null} when absent
     * @param name case name
     * @return immutable sorted symbol map
     * @throws IllegalArgumentException if the member or one of its entries is malformed
     */
    @NotNull
    private static SortedMap<String, SymbolValue> parseSymbols(@Nullable final JsonValue value,
                                                                @NotNull final String name) {
        if (value == null) {
            return Collections.emptySortedMap();
        }
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "host member 'symbols' must be an object");
        }
        final SortedMap<String, SymbolValue> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
            final String symbolName = entry.getKey();
            if (!XiniSymbols.isValidName(symbolName)) {
                throw failure(name, "host symbol name '" + symbolName + "' is not a valid symbol name");
            }
            result.put(symbolName, parseSymbolValue(entry.getValue(), symbolName, name));
        }
        return result;
    }

    /**
     * Parses one string, boolean or signed integer symbol value.
     *
     * @param value JSON symbol value
     * @param symbolName validated symbol name
     * @param name case name
     * @return typed symbol constant
     * @throws IllegalArgumentException if the value has no supported symbol type or malformed text
     */
    @NotNull
    private static SymbolValue parseSymbolValue(@NotNull final JsonValue value,
                                                 @NotNull final String symbolName,
                                                 @NotNull final String name) {
        if (value instanceof final JsonString string) {
            try {
                return SymbolValue.ofString(string.value());
            } catch (final IllegalArgumentException exception) {
                throw failure(name, "host symbol '" + symbolName + "' must be a well-formed string", exception);
            }
        }
        if (value instanceof final JsonBoolean bool) {
            return SymbolValue.ofBool(bool.value());
        }
        if (value instanceof final JsonNumber number && number.isIntegral()) {
            try {
                return SymbolValue.ofLong(number.longValueExact());
            } catch (final ArithmeticException exception) {
                throw unsupportedSymbolValue(name, symbolName, exception);
            }
        }
        throw unsupportedSymbolValue(name, symbolName, null);
    }

    /**
     * Creates the common failure for an unsupported host-symbol JSON value.
     *
     * @param name case name
     * @param symbolName validated symbol name
     * @param cause numeric conversion cause, or {@code null}
     * @return prefixed validation failure
     */
    @NotNull
    private static IllegalArgumentException unsupportedSymbolValue(@NotNull final String name,
                                                                    @NotNull final String symbolName,
                                                                    @Nullable final Throwable cause) {
        final String detail = "host symbol '" + symbolName
                + "' must be a string, a boolean or an integer within long";
        return cause == null ? failure(name, detail) : failure(name, detail, cause);
    }

    /**
     * Parses the duplicate-free array of host override grants.
     *
     * @param value overridable member, or {@code null} when absent
     * @param name case name
     * @return immutable sorted name set
     * @throws IllegalArgumentException if the member or one element is malformed
     */
    @NotNull
    private static SortedSet<String> parseOverridable(@Nullable final JsonValue value,
                                                       @NotNull final String name) {
        if (value == null) {
            return Collections.emptySortedSet();
        }
        if (!(value instanceof final JsonArray array)) {
            throw failure(name, "host member 'overridable' must be an array of strings");
        }
        final SortedSet<String> result = new TreeSet<>();
        for (final JsonValue element : array.elements()) {
            if (!(element instanceof final JsonString string)) {
                throw failure(name, "host member 'overridable' must contain only strings");
            }
            final String symbolName = string.value();
            if (!XiniSymbols.isValidName(symbolName)) {
                throw failure(name, "host member 'overridable' has invalid symbol name '" + symbolName + "'");
            }
            if (!result.add(symbolName)) {
                throw failure(name, "host member 'overridable' repeats '" + symbolName + "'");
            }
        }
        return result;
    }

    /**
     * Parses pinned platform facts.
     *
     * @param value platform member, or {@code null} when absent
     * @param name case name
     * @return immutable platform facts
     * @throws IllegalArgumentException if the object does not contain exactly the three required members
     */
    @NotNull
    private static Platform parsePlatform(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return Platform.DEFAULT;
        }
        if (!(value instanceof final JsonObject object)) {
            throw failure(name, "host member 'platform' must be an object");
        }
        final List<String> members = List.of("java.version", "os.arch", "os.name");
        for (final String member : object.members().keySet()) {
            if (!members.contains(member)) {
                throw failure(name, "unknown host platform member '" + member
                        + "' (known: java.version, os.arch, os.name)");
            }
        }
        for (final String member : members) {
            if (object.find(member) == null) {
                throw failure(name, "host member 'platform' is missing '" + member + "'");
            }
        }
        final String osName = platformString(object.find("os.name"), "os.name", name);
        final String osArch = platformString(object.find("os.arch"), "os.arch", name);
        final int javaFeature = platformJavaFeature(object.find("java.version"), name);
        try {
            return new Platform(osName, osArch, javaFeature);
        } catch (final IllegalArgumentException exception) {
            throw failure(name, "host member 'platform' contains malformed text", exception);
        }
    }

    /**
     * Requires one platform string member.
     *
     * @param value JSON member value
     * @param member member name
     * @param name case name
     * @return decoded string
     * @throws IllegalArgumentException if the member is not a string
     */
    @NotNull
    private static String platformString(@NotNull final JsonValue value,
                                         @NotNull final String member,
                                         @NotNull final String name) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        throw failure(name, "host platform member '" + member + "' must be a string");
    }

    /**
     * Parses the positive Java feature version of a platform object.
     *
     * @param value JSON member value
     * @param name case name
     * @return positive Java feature version
     * @throws IllegalArgumentException if the member is not an integer in the Java {@code int} range
     */
    private static int platformJavaFeature(@NotNull final JsonValue value, @NotNull final String name) {
        if (value instanceof final JsonNumber number && number.isIntegral()) {
            try {
                final long feature = number.longValueExact();
                if (feature >= 1L && feature <= Integer.MAX_VALUE) {
                    return (int) feature;
                }
            } catch (final ArithmeticException exception) {
                return invalidPlatformJavaFeature(name, exception);
            }
        }
        return invalidPlatformJavaFeature(name, null);
    }

    /**
     * Throws the common invalid Java-feature failure while remaining usable in an expression.
     *
     * @param name case name
     * @param cause numeric conversion cause, or {@code null}
     * @return never returns normally
     * @throws IllegalArgumentException always
     */
    private static int invalidPlatformJavaFeature(@NotNull final String name, @Nullable final Throwable cause) {
        final String detail = "host platform member 'java.version' must be an integer from 1 through "
                + Integer.MAX_VALUE;
        throw cause == null ? failure(name, detail) : failure(name, detail, cause);
    }

    /**
     * Parses the script-mode ceiling or its silent default.
     *
     * @param value ceiling member, or {@code null} when absent
     * @param name case name
     * @return parsed immutable script ceiling
     * @throws IllegalArgumentException if the member is not an exact lower-case mode keyword
     */
    @NotNull
    private static ScriptCeiling parseCeiling(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return ScriptCeiling.silent();
        }
        if (!(value instanceof final JsonString string)) {
            throw failure(name, "host member 'ceiling' must be 'deny', 'text' or 'allow'");
        }
        final ScriptMode mode = ScriptMode.ofKeyword(string.value());
        if (mode == null) {
            throw failure(name, "host member 'ceiling' must be 'deny', 'text' or 'allow', not '"
                    + string.value() + "'");
        }
        return ScriptCeiling.of(mode);
    }

    /**
     * Parses the marker requirement or its false default.
     *
     * @param value markerRequired member, or {@code null} when absent
     * @param name case name
     * @return parsed boolean
     * @throws IllegalArgumentException if a present member is not a boolean
     */
    private static boolean parseMarkerRequired(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return false;
        }
        if (value instanceof final JsonBoolean bool) {
            return bool.value();
        }
        throw failure(name, "host member 'markerRequired' must be a boolean");
    }

    /**
     * Parses the forced root level or its automatic default.
     *
     * @param value forcedLevel member, or {@code null} when absent
     * @param name case name
     * @return forced level, or {@code null}
     * @throws IllegalArgumentException if the spelling is not {@code ini} or {@code xini}
     */
    @Nullable
    private static XiniLevel parseForcedLevel(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return null;
        }
        if (value instanceof final JsonString string) {
            return switch (string.value()) {
                case "ini" -> XiniLevel.INI;
                case "xini" -> XiniLevel.XINI;
                default -> throw failure(name,
                        "host member 'forcedLevel' must be 'ini' or 'xini', not '" + string.value() + "'");
            };
        }
        throw failure(name, "host member 'forcedLevel' must be 'ini' or 'xini'");
    }

    /**
     * Parses the INI section separator or its no-separator default.
     *
     * @param value iniSectionSeparator member, or {@code null} when absent
     * @param name case name
     * @return visible separator code point or the no-separator sentinel
     * @throws IllegalArgumentException if a present member is not one visible Unicode scalar value
     */
    private static int parseIniSectionSeparator(@Nullable final JsonValue value, @NotNull final String name) {
        if (value == null) {
            return XiniLoadOptions.NO_INI_SECTION_SEPARATOR;
        }
        if (value instanceof final JsonString string
                && string.value().codePointCount(0, string.value().length()) == 1) {
            final int codePoint = string.value().codePointAt(0);
            if (isVisibleSeparator(codePoint)) {
                return codePoint;
            }
        }
        throw failure(name, "host member 'iniSectionSeparator' must be one visible Unicode scalar value");
    }

    /**
     * Reports whether a code point is accepted by the model's separator option.
     *
     * @param codePoint candidate code point
     * @return whether the value is a visible non-space, non-tab Unicode scalar
     */
    private static boolean isVisibleSeparator(final int codePoint) {
        return Character.isValidCodePoint(codePoint)
                && (codePoint < Character.MIN_SURROGATE || codePoint > Character.MAX_SURROGATE)
                && codePoint != ' ' && codePoint != '\t' && !Character.isISOControl(codePoint);
    }

    /**
     * Creates a consistently prefixed host validation failure.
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
     * Creates a consistently prefixed host validation failure with its cause.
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

    /**
     * Carries what the runs of a case use besides the grants: limits, calls, memo steps, bodies and variable values.
     *
     * @param limits facade limits of the load, with the limits of every script run
     * @param calls function calls of a {@code results} snapshot
     * @param sequence steps of a {@code memo} snapshot, empty for the default steps
     * @param impls body of each host function by name
     * @param environment pinned variable values by name, empty when the process gives them
     * @param allWrites whether every key may be written
     * @param writePrefixes paths below which keys may be written, in manifest order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Execution(@NotNull XiniLimits limits,
                     @NotNull @Unmodifiable List<HostCallSpec> calls,
                     @NotNull @Unmodifiable List<MemoStep> sequence,
                     @NotNull @Unmodifiable SortedMap<String, HostImpl> impls,
                     @NotNull @Unmodifiable SortedMap<String, String> environment,
                     boolean allWrites,
                     @NotNull @Unmodifiable List<XiniPath> writePrefixes) {

        /**
         * Runs with the default limits, no calls, the default steps, no host functions and no writes.
         */
        static final Execution DEFAULT = new Execution(XiniLimits.defaults(), List.of(), List.of(),
                Collections.emptySortedMap(), Collections.emptySortedMap(), false, List.of());

        /**
         * Rejects missing components and freezes the collections.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Execution {
            Objects.requireNonNull(limits, "limits");
            calls = List.copyOf(Objects.requireNonNull(calls, "calls"));
            sequence = List.copyOf(Objects.requireNonNull(sequence, "sequence"));
            impls = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(impls, "impls")));
            environment = Collections.unmodifiableSortedMap(
                    new TreeMap<>(Objects.requireNonNull(environment, "environment")));
            writePrefixes = List.copyOf(Objects.requireNonNull(writePrefixes, "writePrefixes"));
        }
    }

    /**
     * Carries pinned operating-system and Java built-ins.
     *
     * @param osName exact operating-system name
     * @param osArch exact architecture name
     * @param javaFeature positive Java feature version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Platform(@NotNull String osName,
                    @NotNull String osArch,
                    @Range(from = 1, to = Integer.MAX_VALUE) int javaFeature) {

        /**
         * Platform used by every case that does not override the built-ins.
         */
        static final Platform DEFAULT = new Platform("Linux", "amd64", 25);

        /**
         * Rejects null, malformed text and non-positive Java feature versions.
         *
         * @throws NullPointerException if a text component is {@code null}
         * @throws IllegalArgumentException if text is malformed UTF-16 or {@code javaFeature} is below one
         */
        @SuppressWarnings("RequireJavadocComplete")
        Platform {
            Objects.requireNonNull(osName, "osName");
            Objects.requireNonNull(osArch, "osArch");
            if (javaFeature < 1) {
                throw new IllegalArgumentException("javaFeature must be at least 1: " + javaFeature);
            }
            SymbolValue.ofString(osName);
            SymbolValue.ofString(osArch);
        }
    }
}
