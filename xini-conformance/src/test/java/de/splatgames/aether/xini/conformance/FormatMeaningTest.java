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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves over every corpus input that formatting changes no meaning.
 *
 * <p>Each well-formed UTF-8 input is formatted at its group's profile and level, with INI-level files formatted too
 * except under {@code configparser}, where indentation continues a value. A formatted result is loaded again in place
 * of the root, among the same further files, and must yield, per entry path, the same value type, secret flag and
 * typed value, and the same multiset of model-check diagnostics. The written text of a value is not compared: the
 * formatter may re-spell a composite without changing what it means. Every formatted result must also format to
 * itself, and its tokens must equal the input's after the normalizations the formatter performs.
 *
 * <p>The formatter refuses an input when its output would change the parse; the refusals are an exact list, the
 * expected ones and the known defects apart, so a new refusal and a repaired defect both fail the test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatMeaningTest {

    /**
     * Least number of inputs that format to other text, so a moved corpus cannot pass silently.
     */
    private static final int MINIMUM_FORMATTED = 2_400;

    /**
     * Exact number of formatted inputs whose load does not complete on the input side.
     */
    private static final int EXPECTED_NOT_LOADED = 0;

    /**
     * Exact number of inputs skipped because their root is not well-formed UTF-8.
     */
    private static final int EXPECTED_SKIPPED = 18;

    /**
     * Refusals the formatter owes, as {@code label code}: removing leading blanks would turn an indented marker into
     * a real one, and a separate line for each unit would remove the reported error of a documentation comment that
     * stands above several units or before a comma.
     */
    private static final List<String> EXPECTED_REFUSALS = List.of(
            "core/docs/targets/members.diagnostics.corpus/above-a-comma XINI7007",
            "core/docs/targets/members.diagnostics.corpus/shared-line XINI7007",
            "diagnostics/xini-doc-syntax-codes/xini0102/input.xini XINI7007",
            "diagnostics/xini-format-codes/xini7005/input.xini XINI7005",
            "diagnostics/xini-syntax-codes/xini0004/settings.ini XINI7005",
            "level/indented-marker-ini/settings.ini XINI7005",
            "level/indented-marker-xini/app.xini XINI7005",
            "level/shebang-indented-marker/run XINI7005");

    /**
     * Refusals that report a defect of the formatter's own check, as {@code label code}, with the deviation; each is
     * removed once repaired.
     */
    private static final Map<String, String> KNOWN_DEFECTS = Map.of();

    @Test
    @DisplayName("a raw string has no escapes and no interpolation when blanks are removed")
    void rawStringsHaveNoEscapes() {
        assertThat(withoutBlanks("a = 'x\\' + 1 + 'y z'")).isEqualTo("a='x\\'+1+'y z'");
        assertThat(withoutBlanks("a = 'p\\{ q }' + \"s \\{ 1 + 2 } t\"")).isEqualTo("a='p\\{ q }'+\"s \\{1+2} t\"");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("formatting any corpus input keeps its values, its diagnostics and its tokens, and is idempotent")
    void formatPreservesMeaning() {
        final List<String> differences = new ArrayList<>();
        final List<String> refusals = new ArrayList<>();
        int formatted = 0;
        int notLoaded = 0;
        int skipped = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.resolved())) {
            if (!input.text()) {
                skipped++;
                continue;
            }
            final FormatRun run = FormatRun.of(input.root(), input.rootName(), input.profile(), input.level(),
                    options(input.profile()));
            for (final String violation : run.violations()) {
                differences.add(input.label() + ": " + violation);
            }
            final XiniFormatResult.Status status = run.result().status();
            if (status == XiniFormatResult.Status.REFUSED) {
                refusals.add(input.label() + ' ' + firstCode(run.result().diagnostics()));
                continue;
            }
            if (status != XiniFormatResult.Status.FORMATTED) {
                continue;
            }
            formatted++;
            final Map<String, byte[]> files = new LinkedHashMap<>(input.files());
            files.put(input.rootName(), run.output());
            final Meaning before = meaning(input, input.files());
            if (before == null) {
                notLoaded++;
                continue;
            }
            final Meaning after = meaning(input, files);
            if (after == null) {
                differences.add(input.label() + ": the formatted file does not load");
            } else {
                before.compare(after, input.label(), differences);
            }
        }
        assertThat(differences).as("meaning differences").isEmpty();
        assertThat(formatted).as("inputs formatted to other text").isGreaterThanOrEqualTo(MINIMUM_FORMATTED);
        assertThat(notLoaded).as("inputs whose load does not complete").isEqualTo(EXPECTED_NOT_LOADED);
        assertThat(skipped).as("inputs skipped as not UTF-8").isEqualTo(EXPECTED_SKIPPED);
        assertRefusals(refusals);
    }

    /**
     * Requires the refusals to be exactly the expected ones and the listed defects, each by label and code.
     *
     * @param refusals {@code label code} per refused input
     */
    private static void assertRefusals(@NotNull final List<String> refusals) {
        final List<String> allowed = new ArrayList<>(EXPECTED_REFUSALS);
        allowed.addAll(KNOWN_DEFECTS.keySet());
        assertThat(refusals).as("refusals, expected ones and known defects %s", KNOWN_DEFECTS)
                .containsExactlyInAnyOrderElementsOf(allowed);
    }

    /**
     * Chooses the formatter options for a profile: INI-level files are formatted except under {@code configparser}.
     *
     * @param profile profile of the input
     * @return options
     */
    @NotNull
    private static XiniFormatOptions options(@NotNull final XiniProfile profile) {
        return XiniFormatOptions.builder()
                .iniLevel(profile == XiniProfile.CONFIGPARSER
                        ? XiniFormatOptions.IniLevel.KEEP : XiniFormatOptions.IniLevel.FORMAT)
                .build();
    }

    /**
     * Returns the code of the first diagnostic of at least warning severity, the reason of a refusal.
     *
     * @param diagnostics result diagnostics
     * @return code, or {@code <uncoded>}
     */
    @NotNull
    private static String firstCode(@NotNull final List<Diagnostic> diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.severity().isAtLeast(Severity.WARNING) && diagnostic.code() != null) {
                return diagnostic.code().id();
            }
        }
        return "<uncoded>";
    }

    /**
     * Loads one input with the given files and reduces it to its meaning.
     *
     * @param input input supplying root name and load options
     * @param files files of the load, the root among them
     * @return meaning, or {@code null} when the load does not complete
     */
    @Nullable
    private static Meaning meaning(@NotNull final CorpusInputs.Input input, @NotNull final Map<String, byte[]> files) {
        final UnchangedSave.Loaded loaded = UnchangedSave.load(files, input.rootName(), input.configure());
        final XiniResolvedSnapshot snapshot = loaded.evaluator().get(XiniModelQueries.SNAPSHOT, loaded.key());
        if (!snapshot.isLoaded() || snapshot.isTruncated()) {
            return null;
        }
        final Map<String, String> entries = new TreeMap<>();
        for (final ResolvedEntry entry : snapshot.entries()) {
            entries.merge(entry.path().toString(), value(entry), (first, second) -> first + " | " + second);
        }
        loaded.evaluator().get(XiniModelQueries.MODEL_CHECK, loaded.key());
        final Map<String, Integer> diagnostics = new TreeMap<>();
        for (final Diagnostic diagnostic : loaded.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, loaded.key(), Accumulator.DIAGNOSTICS)) {
            diagnostics.merge((diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id()) + ' '
                    + diagnostic.severity().name().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        return new Meaning(entries, diagnostics);
    }

    /**
     * Renders the meaning of one entry: type, secret flag and typed value, never the written text.
     *
     * @param entry resolved entry
     * @return rendering, to be compared and never printed
     */
    @NotNull
    private static String value(@NotNull final ResolvedEntry entry) {
        final XiniValue value = entry.value();
        if (value == null) {
            return "-";
        }
        return render(value, entry.isSecret());
    }

    /**
     * Renders a value for comparison. The rendering holds the content of a secret and of a script, so that equal
     * renderings mean equal values; it is compared and never printed, and a difference names the entry path only.
     *
     * @param value value to render
     * @param secret whether the entry is secret
     * @return rendering
     */
    @NotNull
    private static String render(@NotNull final XiniValue value, final boolean secret) {
        if (value instanceof final XiniValue.Secret masked) {
            return "secret " + render(SecretPayloads.reveal(masked), false);
        }
        final String prefix = secret ? "secret " : "";
        if (value instanceof final XiniValue.Script script) {
            return prefix + "script " + withoutBlanks(script.script().source());
        }
        if (value instanceof final XiniValue.Text text) {
            return prefix + value.type().name() + ' ' + text.value();
        }
        return prefix + value.type().name() + ' ' + CoreSnapshots.typed(value);
    }

    /**
     * Removes the blanks outside string literals of a script text, since the formatter re-spaces scripts.
     *
     * <p>The code of an interpolation {@code \{ ... }} inside a literal is script again, and the formatter re-spaces
     * it as well, so its blanks are removed too and the literal resumes after its closing brace.
     *
     * <p>A raw string in single quotes has no escapes and no interpolation, so a backslash in it ends nothing and
     * opens nothing.
     *
     * @param source script source
     * @return source without blanks outside quotes
     */
    @NotNull
    static String withoutBlanks(@NotNull final String source) {
        final StringBuilder text = new StringBuilder();
        final Deque<Character> resumed = new ArrayDeque<>();
        final Deque<Integer> outerDepths = new ArrayDeque<>();
        char quote = 0;
        int depth = 0;
        for (int index = 0; index < source.length(); index++) {
            final char c = source.charAt(index);
            if (quote != 0) {
                text.append(c);
                if (c == '\\' && quote == '"' && index + 1 < source.length()) {
                    final char escaped = source.charAt(++index);
                    text.append(escaped);
                    if (escaped == '{') {
                        resumed.push(quote);
                        outerDepths.push(depth);
                        quote = 0;
                        depth = 0;
                    }
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
                text.append(c);
            } else if (c == '}' && depth == 0 && !resumed.isEmpty()) {
                text.append(c);
                quote = resumed.pop();
                depth = outerDepths.pop();
            } else if (!Character.isWhitespace(c)) {
                if (c == '{') {
                    depth++;
                } else if (c == '}' && depth > 0) {
                    depth--;
                }
                text.append(c);
            }
        }
        return text.toString();
    }

    /**
     * The meaning of one load: entry renderings by path and model-check diagnostic counts by code and severity.
     *
     * @param entries rendering per entry path
     * @param diagnostics count per {@code code severity}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Meaning(@NotNull Map<String, String> entries, @NotNull Map<String, Integer> diagnostics) {

        /**
         * Adds a line per difference between this meaning and the other's.
         *
         * @param other meaning after formatting
         * @param label input label
         * @param differences sink for difference lines
         */
        void compare(@NotNull final Meaning other, @NotNull final String label,
                     @NotNull final List<String> differences) {
            if (!this.entries.keySet().equals(other.entries.keySet())) {
                differences.add(label + ": entry paths differ");
            } else {
                for (final Map.Entry<String, String> entry : this.entries.entrySet()) {
                    if (!entry.getValue().equals(other.entries.get(entry.getKey()))) {
                        differences.add(label + ": the value of " + entry.getKey() + " differs");
                    }
                }
            }
            if (!this.diagnostics.equals(other.diagnostics)) {
                differences.add(label + ": diagnostics differ " + this.diagnostics + " -> " + other.diagnostics);
            }
        }
    }
}
