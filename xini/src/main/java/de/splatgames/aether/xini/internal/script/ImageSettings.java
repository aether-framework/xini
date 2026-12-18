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
package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * Writes the settings that decide what the files of a load mean as named text, and applies such text to a loader.
 *
 * <p>A state image carries this text so that a load in another process can repeat the host's load: the profile, the
 * forced level, the version marker, the INI section separator, the syntax, load and script limits, and the
 * preprocessor symbols after the host's environment was read. Built-in symbols are written so that a difference can
 * be named, and the platform facts among them (operating-system name and architecture, Java feature version) are
 * applied, so a worker evaluates a script's {@code os.*} and {@code java.version} with the host's values. The
 * character set is not a setting of the image because files travel as decoded text, and links are not followed
 * because the worker resolves includes from the shipped files only; the limit on reported errors cannot change a
 * value, since the host's load already succeeded. Overrides are applied leniently: a host load that succeeded had no
 * refused override, so leniency changes nothing about its meaning.
 *
 * <p>The names are stable within one release and are not a public format. A value is never shown in a message.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ImageSettings {

    /**
     * Name of the profile setting.
     */
    @NotNull
    private static final String PROFILE = "profile";

    /**
     * Name of the forced-level setting.
     */
    @NotNull
    private static final String LEVEL = "level";

    /**
     * Name of the version-marker setting.
     */
    @NotNull
    private static final String MARKER = "marker";

    /**
     * Name of the INI section separator setting.
     */
    @NotNull
    private static final String SEPARATOR = "separator";

    /**
     * Prefix of a host symbol.
     */
    @NotNull
    private static final String DEFINE = "define.";

    /**
     * Prefix of a built-in symbol.
     */
    @NotNull
    private static final String BUILT_IN = "builtin.";

    /**
     * Prefix of a symbol a file may change.
     */
    @NotNull
    private static final String OVERRIDABLE = "overridable.";

    /**
     * Not instantiable.
     */
    private ImageSettings() {
    }

    /**
     * Writes the settings of one load.
     *
     * @param options load options the host's load ran with
     * @param script script limits of the host's loader
     * @return the settings by name, in name order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable SequencedMap<String, String> encode(@NotNull final XiniLoadOptions options,
                                                                   @NotNull final ScriptLimits script) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(script, "script");
        final TreeMap<String, String> out = new TreeMap<>();
        out.put(PROFILE, options.profile().name());
        final XiniLevel level = options.forcedLevel();
        if (level != null) {
            out.put(LEVEL, level.name());
        }
        out.put(MARKER, Boolean.toString(options.isMarkerRequired()));
        if (options.iniSectionSeparator() >= 0) {
            out.put(SEPARATOR, Integer.toString(options.iniSectionSeparator()));
        }
        final SyntaxLimits syntax = options.syntaxLimits();
        out.put("syntax.maxTokens", Integer.toString(syntax.maxTokens()));
        out.put("syntax.maxModeDepth", Integer.toString(syntax.maxModeDepth()));
        out.put("syntax.maxNesting", Integer.toString(syntax.maxNesting()));
        out.put("syntax.maxParserFuel", Integer.toString(syntax.maxParserFuel()));
        out.put("syntax.maxRepeatedErrors", Integer.toString(syntax.maxRepeatedErrors()));
        out.put("syntax.maxConditionalNesting", Integer.toString(syntax.maxConditionalNesting()));
        out.put("syntax.maxConditionNesting", Integer.toString(syntax.maxConditionNesting()));
        out.put("syntax.maxPathDepth", Integer.toString(syntax.maxPathDepth()));
        final LoadLimits load = options.limits();
        out.put("load.maxIncludeDepth", Integer.toString(load.maxIncludeDepth()));
        out.put("load.maxFiles", Integer.toString(load.maxFiles()));
        out.put("load.maxFileBytes", Integer.toString(load.maxFileBytes()));
        out.put("load.maxTotalBytes", Long.toString(load.maxTotalBytes()));
        out.put("load.maxKeys", Integer.toString(load.maxKeys()));
        out.put("load.maxHeaderSymbols", Integer.toString(load.maxHeaderSymbols()));
        out.put("load.maxIncludeRequests", Integer.toString(load.maxIncludeRequests()));
        out.put("load.maxLoadSteps", Long.toString(load.maxLoadSteps()));
        out.put("script.maxSteps", Long.toString(script.maxSteps()));
        out.put("script.maxCallDepth", Integer.toString(script.maxCallDepth()));
        out.put("script.maxAllocationUnits", Long.toString(script.maxAllocationUnits()));
        out.put("script.maxLength", Integer.toString(script.maxLength()));
        out.put("script.deadline", script.deadline().toString());
        final XiniSymbols symbols = options.symbols();
        for (final String name : symbols.names()) {
            final XiniSymbols.Origin origin = symbols.originOf(name);
            final SymbolValue value = symbols.find(name);
            if (value != null && origin != null && origin != XiniSymbols.Origin.FILE) {
                out.put((origin == XiniSymbols.Origin.HOST ? DEFINE : BUILT_IN) + name, symbol(value));
            }
            if (symbols.isOverridable(name)) {
                out.put(OVERRIDABLE + name, "true");
            }
        }
        return Collections.unmodifiableSequencedMap(out);
    }

    /**
     * Applies written settings to the settings of a loader.
     *
     * <p>Every setting the text names replaces the loader's; the host symbols are replaced as a whole.
     * The platform built-ins are applied. Overrides become lenient.
     *
     * @param settings settings of the loader
     * @param image settings by name, as {@link #encode} wrote them
     * @return the new settings
     * @throws NullPointerException if an argument or an entry is {@code null}
     * @throws IllegalArgumentException if a name is unknown or a value is malformed; the message names the setting,
     *         never its value
     */
    @NotNull
    public static LoadSettings apply(@NotNull final LoadSettings settings, @NotNull final Map<String, String> image) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(image, "image");
        SyntaxLimits syntax = settings.syntaxLimits();
        LoadLimits load = settings.loadLimits();
        ScriptLimits script = settings.scriptLimits();
        LoadSettings result = settings.withLenientOverrides(true);
        final XiniSymbols.Builder symbols = XiniSymbols.builder();
        final Map<String, String> platform = new TreeMap<>();
        for (final Map.Entry<String, String> entry : image.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "image key");
            final String value = Objects.requireNonNull(entry.getValue(), "image value");
            try {
                if (name.startsWith(DEFINE)) {
                    final XiniSymbols.Builder _ = symbols.define(name.substring(DEFINE.length()), parseSymbol(value));
                } else if (name.startsWith(OVERRIDABLE)) {
                    final XiniSymbols.Builder _ = symbols.overridable(name.substring(OVERRIDABLE.length()));
                } else if (name.startsWith(BUILT_IN)) {
                    platform.put(name.substring(BUILT_IN.length()), value);
                } else if (name.startsWith("syntax.")) {
                    syntax = syntax(syntax, name, value);
                } else if (name.startsWith("load.")) {
                    load = load(load, name, value);
                } else if (name.startsWith("script.")) {
                    script = script(script, name, value);
                } else {
                    result = header(result, name, value);
                }
            } catch (final IllegalArgumentException | DateTimeParseException malformed) {
                throw new IllegalArgumentException("the load setting '" + name + "' cannot be applied");
            }
        }
        try {
            final String osName = platform.get("os.name");
            final String osArch = platform.get("os.arch");
            final String feature = platform.get("java.version");
            if (osName != null && osArch != null && feature != null) {
                final SymbolValue.Constant version = (SymbolValue.Constant) parseSymbol(feature);
                final XiniSymbols.Builder _ = symbols.platform(
                        ((SymbolValue.Constant) parseSymbol(osName)).stringValue(),
                        ((SymbolValue.Constant) parseSymbol(osArch)).stringValue(),
                        Math.toIntExact(version.longValue()));
            }
        } catch (final IllegalArgumentException | IllegalStateException | ArithmeticException
                       | ClassCastException malformed) {
            throw new IllegalArgumentException("the load setting 'builtin' cannot be applied");
        }
        return result.withLimits(syntax, load, script, result.maxErrors(), result.followsLinks())
                .withHostSymbols(symbols.build());
    }

    /**
     * Applies one setting of the file header's interpretation.
     *
     * @param settings settings so far
     * @param name the setting's name
     * @param value its text
     * @return the new settings
     * @throws IllegalArgumentException if the name is unknown or the value is malformed
     */
    @NotNull
    private static LoadSettings header(@NotNull final LoadSettings settings, @NotNull final String name,
                                       @NotNull final String value) {
        return switch (name) {
            case PROFILE -> settings.withProfile(XiniProfile.valueOf(value));
            case LEVEL -> settings.withForcedLevel(XiniLevel.valueOf(value));
            case MARKER -> settings.withMarkerRequired(parseBoolean(value));
            case SEPARATOR -> settings.withIniSectionSeparator(Integer.parseInt(value));
            default -> throw new IllegalArgumentException("unknown setting");
        };
    }

    /**
     * Applies one syntax limit.
     *
     * @param limits limits so far
     * @param name the setting's name
     * @param value its text
     * @return the new limits
     * @throws IllegalArgumentException if the name is unknown or the value is malformed
     */
    @NotNull
    private static SyntaxLimits syntax(@NotNull final SyntaxLimits limits, @NotNull final String name,
                                       @NotNull final String value) {
        final int number = Integer.parseInt(value);
        return switch (name) {
            case "syntax.maxTokens" -> limits.withMaxTokens(number);
            case "syntax.maxModeDepth" -> limits.withMaxModeDepth(number);
            case "syntax.maxNesting" -> limits.withMaxNesting(number);
            case "syntax.maxParserFuel" -> limits.withMaxParserFuel(number);
            case "syntax.maxRepeatedErrors" -> limits.withMaxRepeatedErrors(number);
            case "syntax.maxConditionalNesting" -> limits.withMaxConditionalNesting(number);
            case "syntax.maxConditionNesting" -> limits.withMaxConditionNesting(number);
            case "syntax.maxPathDepth" -> limits.withMaxPathDepth(number);
            default -> throw new IllegalArgumentException("unknown setting");
        };
    }

    /**
     * Applies one load limit.
     *
     * @param limits limits so far
     * @param name the setting's name
     * @param value its text
     * @return the new limits
     * @throws IllegalArgumentException if the name is unknown or the value is malformed
     */
    @NotNull
    private static LoadLimits load(@NotNull final LoadLimits limits, @NotNull final String name,
                                   @NotNull final String value) {
        return switch (name) {
            case "load.maxIncludeDepth" -> limits.withMaxIncludeDepth(Integer.parseInt(value));
            case "load.maxFiles" -> limits.withMaxFiles(Integer.parseInt(value));
            case "load.maxFileBytes" -> limits.withMaxFileBytes(Integer.parseInt(value));
            case "load.maxTotalBytes" -> limits.withMaxTotalBytes(Long.parseLong(value));
            case "load.maxKeys" -> limits.withMaxKeys(Integer.parseInt(value));
            case "load.maxHeaderSymbols" -> limits.withMaxHeaderSymbols(Integer.parseInt(value));
            case "load.maxIncludeRequests" -> limits.withMaxIncludeRequests(Integer.parseInt(value));
            case "load.maxLoadSteps" -> limits.withMaxLoadSteps(Long.parseLong(value));
            default -> throw new IllegalArgumentException("unknown setting");
        };
    }

    /**
     * Applies one script limit.
     *
     * @param limits limits so far
     * @param name the setting's name
     * @param value its text
     * @return the new limits
     * @throws IllegalArgumentException if the name is unknown or the value is malformed
     * @throws DateTimeParseException if a duration is malformed
     */
    @NotNull
    private static ScriptLimits script(@NotNull final ScriptLimits limits, @NotNull final String name,
                                       @NotNull final String value) {
        return switch (name) {
            case "script.maxSteps" -> limits.withMaxSteps(Long.parseLong(value));
            case "script.maxCallDepth" -> limits.withMaxCallDepth(Integer.parseInt(value));
            case "script.maxAllocationUnits" -> limits.withMaxAllocationUnits(Long.parseLong(value));
            case "script.maxLength" -> limits.withMaxLength(Integer.parseInt(value));
            case "script.deadline" -> limits.withDeadline(Duration.parse(value));
            default -> throw new IllegalArgumentException("unknown setting");
        };
    }

    /**
     * Writes one symbol value with its type.
     *
     * @param value the value
     * @return for example {@code long:3}
     */
    @NotNull
    private static String symbol(@NotNull final SymbolValue value) {
        final SymbolValue.Constant constant = (SymbolValue.Constant) value;
        final String text = switch (constant.type()) {
            case BOOL -> Boolean.toString(constant.booleanValue());
            case LONG -> Long.toString(constant.longValue());
            case STRING -> constant.stringValue();
        };
        return constant.type().keyword() + ':' + text;
    }

    /**
     * Reads one symbol value written by {@link #symbol}.
     *
     * @param text the written value
     * @return the value
     * @throws IllegalArgumentException if the text is malformed
     */
    @NotNull
    private static SymbolValue parseSymbol(@NotNull final String text) {
        final int colon = text.indexOf(':');
        if (colon < 0) {
            throw new IllegalArgumentException("malformed symbol");
        }
        final String body = text.substring(colon + 1);
        final SymbolType type = type(text.substring(0, colon));
        return switch (type) {
            case BOOL -> SymbolValue.ofBool(parseBoolean(body));
            case LONG -> SymbolValue.ofLong(Long.parseLong(body));
            case STRING -> SymbolValue.ofString(body);
        };
    }

    /**
     * Finds a symbol type by its keyword.
     *
     * @param keyword the keyword
     * @return the type
     * @throws IllegalArgumentException if no type has the keyword
     */
    @NotNull
    private static SymbolType type(@NotNull final String keyword) {
        for (final SymbolType type : SymbolType.values()) {
            if (type.keyword().equals(keyword)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown symbol type");
    }

    /**
     * Reads a strict boolean.
     *
     * @param text {@code true} or {@code false}
     * @return the value
     * @throws IllegalArgumentException if the text is neither
     */
    private static boolean parseBoolean(@NotNull final String text) {
        return switch (text) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("malformed boolean");
        };
    }
}
