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

package de.splatgames.aether.xini.examples.reference;

import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.examples.tutorial.SampleFiles;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.LongConsumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the default, the strict preset and the largest accepted value of every limit a load has to one table.
 *
 * <p>The table {@code /examples/reference/limits.tsv} lists each limit once. A changed default, preset or bound fails
 * here until the table is changed with it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LimitDefaultsTest {

    /**
     * Class-path location of the table.
     */
    private static final String TABLE = "/examples/reference/limits.tsv";

    /**
     * Marker of a column that does not apply.
     */
    private static final String NONE = "-";

    @Test
    @DisplayName("every limit has the default, strict preset and largest value of the table")
    void tableMatchesTheLimits() {
        final Map<String, List<String>> expected = table();
        final Map<String, List<String>> actual = actual();
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(actual.keySet()), "limit names");
        for (final Map.Entry<String, List<String>> row : expected.entrySet()) {
            assertEquals(row.getValue(), actual.get(row.getKey()), row.getKey());
        }
    }

    @Test
    @DisplayName("each numeric largest value is accepted by its setter and one more is refused")
    void largestValuesAreTheBounds() {
        final Map<String, LongConsumer> setters = setters();
        final Map<String, List<String>> expected = table();
        for (final Map.Entry<String, LongConsumer> setter : setters.entrySet()) {
            final long ceiling = Long.parseLong(expected.get(setter.getKey()).get(2));
            assertDoesNotThrow(() -> setter.getValue().accept(ceiling), setter.getKey());
            if (ceiling < Long.MAX_VALUE) {
                assertThrows(IllegalArgumentException.class, () -> setter.getValue().accept(ceiling + 1),
                        setter.getKey());
            }
        }
        assertDoesNotThrow(() -> XiniLimits.defaults().withScriptDeadline(Duration.ofHours(1)));
        assertThrows(IllegalArgumentException.class,
                () -> XiniLimits.defaults().withScriptDeadline(Duration.ofHours(1).plusNanos(1)));
    }

    /**
     * Reads the table.
     *
     * @return rows by limit name: default, strict preset and largest value
     */
    @NotNull
    private static Map<String, List<String>> table() {
        final Map<String, List<String>> rows = new LinkedHashMap<>();
        for (final String line : SampleFiles.read(TABLE).split("\n")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            final String[] cells = line.split("\t");
            assertEquals(4, cells.length, line);
            rows.put(cells[0], List.of(cells[1], cells[2], cells[3]));
        }
        return rows;
    }

    /**
     * Reads every limit from the presets and the bound constants.
     *
     * @return rows by limit name in table order
     */
    @NotNull
    private static Map<String, List<String>> actual() {
        final Map<String, List<String>> rows = new LinkedHashMap<>();
        final XiniLimits normal = XiniLimits.defaults();
        final XiniLimits strict = XiniLimits.strict();
        syntax(rows, "maxTokens", SyntaxLimits::maxTokens, SyntaxLimits.MAX_TOKENS_CEILING);
        syntax(rows, "maxModeDepth", SyntaxLimits::maxModeDepth, SyntaxLimits.MAX_MODE_DEPTH_CEILING);
        syntax(rows, "maxNesting", SyntaxLimits::maxNesting, SyntaxLimits.MAX_NESTING_CEILING);
        syntax(rows, "maxParserFuel", SyntaxLimits::maxParserFuel, Integer.MAX_VALUE);
        syntax(rows, "maxRepeatedErrors", SyntaxLimits::maxRepeatedErrors, SyntaxLimits.MAX_REPEATED_ERRORS_CEILING);
        syntax(rows, "maxConditionalNesting", SyntaxLimits::maxConditionalNesting, SyntaxLimits.MAX_NESTING_CEILING);
        syntax(rows, "maxConditionNesting", SyntaxLimits::maxConditionNesting, SyntaxLimits.MAX_NESTING_CEILING);
        syntax(rows, "maxPathDepth", SyntaxLimits::maxPathDepth, SyntaxLimits.MAX_PATH_DEPTH_CEILING);
        load(rows, "maxIncludeDepth", LoadLimits::maxIncludeDepth, LoadLimits.MAX_INCLUDE_DEPTH_CEILING);
        load(rows, "maxFiles", LoadLimits::maxFiles, LoadLimits.MAX_FILES_CEILING);
        load(rows, "maxFileBytes", LoadLimits::maxFileBytes, LoadLimits.MAX_FILE_BYTES_CEILING);
        load(rows, "maxTotalBytes", LoadLimits::maxTotalBytes, Long.MAX_VALUE);
        load(rows, "maxKeys", LoadLimits::maxKeys, LoadLimits.MAX_KEYS_CEILING);
        load(rows, "maxHeaderSymbols", LoadLimits::maxHeaderSymbols, LoadLimits.MAX_HEADER_SYMBOLS_CEILING);
        load(rows, "maxIncludeRequests", LoadLimits::maxIncludeRequests, LoadLimits.MAX_INCLUDE_REQUESTS_CEILING);
        load(rows, "maxLoadSteps", LoadLimits::maxLoadSteps, Long.MAX_VALUE);
        script(rows, "maxSteps", ScriptLimits::maxSteps, Long.MAX_VALUE);
        script(rows, "maxCallDepth", ScriptLimits::maxCallDepth, ScriptLimits.MAX_CALL_DEPTH_CEILING);
        script(rows, "maxAllocationUnits", ScriptLimits::maxAllocationUnits, Long.MAX_VALUE);
        script(rows, "maxLength", ScriptLimits::maxLength, ScriptLimits.MAX_LENGTH_CEILING);
        script(rows, "deadline", ScriptLimits::deadline, ScriptLimits.MAX_DEADLINE);
        rows.put("report.maxErrors", List.of(text(normal.maxErrors()), text(strict.maxErrors()),
                text(XiniLimits.MAX_ERRORS_CEILING)));
        rows.put("report.symbolicLinks", List.of(links(normal), links(strict), NONE));
        final IsolationSettings isolation = IsolationSettings.defaults();
        isolation(rows, "workers", isolation.workers(), IsolationSettings.MAX_WORKERS);
        isolation(rows, "maxQueued", isolation.maxQueued(), IsolationSettings.MAX_QUEUED);
        isolation(rows, "recycleAfterTasks", isolation.recycleAfterTasks(), Integer.MAX_VALUE);
        isolation(rows, "heapBytes", isolation.heapBytes(), Long.MAX_VALUE);
        isolation(rows, "metaspaceBytes", isolation.metaspaceBytes(), Long.MAX_VALUE);
        isolation(rows, "wallTime", isolation.wallTime(), null);
        isolation(rows, "startTimeout", isolation.startTimeout(), null);
        isolation(rows, "maxFrameBytes", isolation.maxFrameBytes(), 1_073_741_824);
        return rows;
    }

    /**
     * Returns the setters whose largest value is checked at its bound.
     *
     * @return setters by limit name
     */
    @NotNull
    private static Map<String, LongConsumer> setters() {
        final Map<String, LongConsumer> setters = new LinkedHashMap<>();
        final SyntaxLimits syntax = SyntaxLimits.defaults();
        setters.put("syntax.maxTokens", value -> syntax.withMaxTokens(Math.toIntExact(value)));
        setters.put("syntax.maxModeDepth", value -> syntax.withMaxModeDepth(Math.toIntExact(value)));
        setters.put("syntax.maxNesting", value -> syntax.withMaxNesting(Math.toIntExact(value)));
        setters.put("syntax.maxRepeatedErrors", value -> syntax.withMaxRepeatedErrors(Math.toIntExact(value)));
        setters.put("syntax.maxConditionalNesting",
                value -> syntax.withMaxConditionalNesting(Math.toIntExact(value)));
        setters.put("syntax.maxConditionNesting", value -> syntax.withMaxConditionNesting(Math.toIntExact(value)));
        setters.put("syntax.maxPathDepth", value -> syntax.withMaxPathDepth(Math.toIntExact(value)));
        final LoadLimits load = LoadLimits.defaults();
        setters.put("load.maxIncludeDepth", value -> load.withMaxIncludeDepth(Math.toIntExact(value)));
        setters.put("load.maxFiles", value -> load.withMaxFiles(Math.toIntExact(value)));
        setters.put("load.maxFileBytes", value -> load.withMaxFileBytes(Math.toIntExact(value)));
        setters.put("load.maxTotalBytes", load::withMaxTotalBytes);
        setters.put("load.maxKeys", value -> load.withMaxKeys(Math.toIntExact(value)));
        setters.put("load.maxHeaderSymbols", value -> load.withMaxHeaderSymbols(Math.toIntExact(value)));
        setters.put("load.maxIncludeRequests", value -> load.withMaxIncludeRequests(Math.toIntExact(value)));
        setters.put("load.maxLoadSteps", load::withMaxLoadSteps);
        final ScriptLimits script = ScriptLimits.defaults();
        setters.put("script.maxSteps", script::withMaxSteps);
        setters.put("script.maxCallDepth", value -> script.withMaxCallDepth(Math.toIntExact(value)));
        setters.put("script.maxAllocationUnits", script::withMaxAllocationUnits);
        setters.put("script.maxLength", value -> script.withMaxLength(Math.toIntExact(value)));
        setters.put("report.maxErrors", value -> XiniLimits.defaults().withMaxErrors(Math.toIntExact(value)));
        final IsolationSettings isolation = IsolationSettings.defaults();
        setters.put("isolation.workers", value -> isolation.withWorkers(Math.toIntExact(value)));
        setters.put("isolation.maxQueued", value -> isolation.withMaxQueued(Math.toIntExact(value)));
        setters.put("isolation.maxFrameBytes", value -> isolation.withMaxFrameBytes(Math.toIntExact(value)));
        return setters;
    }

    /**
     * Adds one syntax limit.
     *
     * @param rows destination
     * @param name accessor name
     * @param read accessor
     * @param ceiling largest accepted value
     */
    private static void syntax(@NotNull final Map<String, List<String>> rows, @NotNull final String name,
                               @NotNull final Function<SyntaxLimits, Object> read, @NotNull final Object ceiling) {
        rows.put("syntax." + name, List.of(text(read.apply(XiniLimits.defaults().syntax())),
                text(read.apply(XiniLimits.strict().syntax())), text(ceiling)));
    }

    /**
     * Adds one load limit.
     *
     * @param rows destination
     * @param name accessor name
     * @param read accessor
     * @param ceiling largest accepted value
     */
    private static void load(@NotNull final Map<String, List<String>> rows, @NotNull final String name,
                             @NotNull final Function<LoadLimits, Object> read, @NotNull final Object ceiling) {
        rows.put("load." + name, List.of(text(read.apply(XiniLimits.defaults().load())),
                text(read.apply(XiniLimits.strict().load())), text(ceiling)));
    }

    /**
     * Adds one script limit.
     *
     * @param rows destination
     * @param name accessor name
     * @param read accessor
     * @param ceiling largest accepted value
     */
    private static void script(@NotNull final Map<String, List<String>> rows, @NotNull final String name,
                               @NotNull final Function<ScriptLimits, Object> read, @NotNull final Object ceiling) {
        rows.put("script." + name, List.of(text(read.apply(XiniLimits.defaults().script())),
                text(read.apply(XiniLimits.strict().script())), text(ceiling)));
    }

    /**
     * Adds one isolation setting, which has no strict preset.
     *
     * @param rows destination
     * @param name accessor name
     * @param value default value
     * @param ceiling largest accepted value, or {@code null} when none is stated
     */
    private static void isolation(@NotNull final Map<String, List<String>> rows, @NotNull final String name,
                                  @NotNull final Object value, @Nullable final Object ceiling) {
        final List<String> cells = new ArrayList<>(List.of(text(value), NONE, ceiling == null ? NONE : text(ceiling)));
        rows.put("isolation." + name, List.copyOf(cells));
    }

    /**
     * Returns how a limit set treats symbolic links, as its summary names it.
     *
     * @param limits limit set
     * @return {@code follow} or {@code never}
     */
    @NotNull
    private static String links(@NotNull final XiniLimits limits) {
        return limits.toString().contains("symbolicLinks=follow") ? "follow" : "never";
    }

    /**
     * Writes one value as the table spells it.
     *
     * @param value number or duration
     * @return its text
     */
    @NotNull
    private static String text(@NotNull final Object value) {
        return value.toString();
    }
}
