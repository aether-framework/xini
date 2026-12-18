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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticInvariants;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Applies losslessness, diagnostic and determinism invariants to syntax subjects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxChecks {

    /**
     * Largest input whose every UTF-16 prefix is parsed individually.
     */
    static final int FULL_PREFIX_LIMIT = 4_096;

    /**
     * Stable shape required of every primary diagnostic code exposed by XINI.
     */
    static final Pattern XINI_CODE = Pattern.compile("XINI[0-9]{4}");

    /**
     * Maximum primary-code violations retained in one assertion message.
     */
    private static final int MAX_CODE_VIOLATIONS = 20;

    /**
     * Prevents instantiation of the syntax-check utility.
     */
    private SyntaxChecks() {
    }

    /**
     * Asserts that the syntax tree reproduces the supplied input exactly.
     *
     * @param name case name used in a bounded failure message
     * @param parse completed syntax parse
     * @param input exact expected tree text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if tree text differs from {@code input}
     */
    static void lossless(@NotNull final String name,
                         @NotNull final XiniParse parse,
                         @NotNull final String input) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parse, "parse");
        Objects.requireNonNull(input, "input");
        final String treeText = parse.tree().text();
        if (treeText.equals(input)) {
            return;
        }
        final int shared = Math.min(input.length(), treeText.length());
        int difference = 0;
        while (difference < shared && input.charAt(difference) == treeText.charAt(difference)) {
            difference++;
        }
        throw new AssertionError(name + ": tree text differs from the input at offset " + difference
                + " (input " + input.length() + " units, tree " + treeText.length() + " units)");
    }

    /**
     * Parses a bounded set of every UTF-16 prefix and applies losslessness and primary-code checks.
     *
     * @param name case name used to identify each prefix
     * @param profile loader profile to apply
     * @param input exact decoded source text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a prefix violates an invariant
     */
    static void everyPrefix(@NotNull final String name,
                            @NotNull final XiniProfile profile,
                            @NotNull final String input) {
        Objects.requireNonNull(profile, "profile");
        everyPrefix(name, XiniParseOptions.defaults().withProfile(profile), input);
    }

    /**
     * Parses every selected prefix using caller-selected options and applies syntax invariants.
     *
     * @param name case name used to identify each prefix
     * @param options complete INI parser configuration
     * @param input exact decoded source text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a prefix violates an invariant
     */
    static void everyPrefix(@NotNull final String name,
                            @NotNull final XiniParseOptions options,
                            @NotNull final String input) {
        everyPrefix(name, XiniLevel.INI, options, input);
    }

    /**
     * Parses every selected prefix at one forced language level and applies syntax invariants.
     *
     * @param name case name used to identify each prefix
     * @param level forced language level
     * @param options complete parser configuration
     * @param input exact decoded source text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a prefix violates an invariant
     */
    static void everyPrefix(@NotNull final String name,
                            @NotNull final XiniLevel level,
                            @NotNull final XiniParseOptions options,
                            @NotNull final String input) {
        everyPrefix(name, level, options, input, UnaryOperator.identity());
    }

    /**
     * Parses every selected prefix with a package-local diagnostics control for runner meta-tests.
     *
     * @param name case name used to identify each prefix
     * @param level forced language level
     * @param options complete parser configuration
     * @param input exact decoded source text
     * @param diagnostics transformation applied immediately before the primary-code check
     * @throws NullPointerException if an argument or transformed diagnostic list is {@code null}
     * @throws AssertionError if a prefix violates an invariant
     */
    static void everyPrefix(@NotNull final String name,
                            @NotNull final XiniLevel level,
                            @NotNull final XiniParseOptions options,
                            @NotNull final String input,
                            @NotNull final UnaryOperator<DiagnosticList> diagnostics) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(diagnostics, "diagnostics");
        for (final int end : prefixPositions(input.length())) {
            final String prefixName = name + "[0.." + end + ']';
            final String prefix = input.substring(0, end);
            final XiniParse parse = level == XiniLevel.XINI
                    ? XiniSyntax.parse(options, prefix) : IniSyntax.parse(options, prefix);
            lossless(prefixName, parse, prefix);
            primaryCodes(prefixName,
                    Objects.requireNonNull(diagnostics.apply(parse.diagnostics()), "diagnostics result"));
        }
    }

    /**
     * Appends one synthetic framework token-limit diagnostic for runner reachability controls.
     *
     * @param diagnostics diagnostics produced by the real parse
     * @return a finished list containing the supplied diagnostics followed by {@code AN0106@2..12}
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    @NotNull
    static DiagnosticList withFrameworkTokenLimit(@NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostics combined = Diagnostics.create();
        combined.emitAll(diagnostics);
        combined.report(LexCodes.TOO_MANY_TOKENS, Span.of(SourceId.of(1), 2, 12),
                Arg.number("limit", 2));
        return combined.finish();
    }

    /**
     * Asserts that every primary diagnostic code belongs to the XINI numeric code space.
     *
     * @param name case name used in the failure report
     * @param diagnostics diagnostics to inspect in list order
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a diagnostic is uncoded or has a non-XINI primary code
     */
    static void primaryCodes(@NotNull final String name, @NotNull final DiagnosticList diagnostics) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final List<String> violations = new ArrayList<>();
        for (int index = 0; index < diagnostics.size(); index++) {
            final Diagnostic diagnostic = diagnostics.get(index);
            final DiagnosticCode code = diagnostic.code();
            if (code != null && XINI_CODE.matcher(code.id()).matches()) {
                continue;
            }
            if (violations.size() < MAX_CODE_VIOLATIONS) {
                final Span span = diagnostic.anchorSpan();
                final int start = span == null ? -1 : span.start();
                final int end = span == null ? -1 : span.end();
                final String id = code == null ? "<no code>" : code.id();
                violations.add(name + ": diagnostic #" + index + " at " + start + ".." + end
                        + " has the primary code " + id
                        + "; a rendered XINI diagnostic carries a XINI code");
            }
        }
        if (!violations.isEmpty()) {
            final int omitted = countInvalidCodes(diagnostics) - violations.size();
            final StringBuilder message = new StringBuilder(String.join("\n", violations));
            if (omitted > 0) {
                message.append("\n... and ").append(omitted).append(" more");
            }
            throw new AssertionError(message.toString());
        }
    }

    /**
     * Asserts structural validity and renderability of all diagnostics from one parse.
     *
     * @param parse completed syntax parse
     * @throws NullPointerException if {@code parse} is {@code null}
     * @throws AssertionError if a diagnostic or renderer violates an invariant
     */
    static void wellFormed(@NotNull final XiniParse parse) {
        Objects.requireNonNull(parse, "parse");
        wellFormed(parse.diagnostics(), parse.unit().map());
    }

    /**
     * Asserts structural validity and renderability against an explicit source map for a negative control.
     *
     * @param diagnostics diagnostics to validate
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a diagnostic or renderer violates an invariant
     */
    static void wellFormed(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        DiagnosticInvariants.assertWellFormed(diagnostics, sources);
        DiagnosticInvariants.assertRenderable(diagnostics, sources);
    }

    /**
     * Asserts that two fresh parses of one input have byte-for-byte equal dumps.
     *
     * @param name case name used in the failure report
     * @param profile loader profile to apply
     * @param input exact decoded source text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the two dumps differ
     */
    static void deterministic(@NotNull final String name,
                              @NotNull final XiniProfile profile,
                              @NotNull final String input) {
        Objects.requireNonNull(profile, "profile");
        deterministic(name, XiniParseOptions.defaults().withProfile(profile), input);
    }

    /**
     * Asserts that two fresh parses with caller-selected options have equal dumps.
     *
     * @param name case name used in the failure report
     * @param options complete INI parser configuration
     * @param input exact decoded source text
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the two dumps differ
     */
    static void deterministic(@NotNull final String name,
                              @NotNull final XiniParseOptions options,
                              @NotNull final String input) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(input, "input");
        if (!IniSyntax.tree(options, input).equals(IniSyntax.tree(options, input))) {
            throw new AssertionError(name + ": two parses of one input differ");
        }
    }

    /**
     * Creates the complete invariant callback for every syntax input.
     *
     * @param profile loader profile to apply
     * @return stateless thread-safe callback
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    static CaseCheck all(@NotNull final XiniProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return all(XiniParseOptions.defaults().withProfile(profile));
    }

    /**
     * Creates the complete invariant callback using caller-selected parse options.
     *
     * @param options complete INI parser configuration
     * @return stateless thread-safe callback
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    static CaseCheck all(@NotNull final XiniParseOptions options) {
        Objects.requireNonNull(options, "options");
        return all(options, (name, input) -> everyPrefix(name, options, input));
    }

    /**
     * Creates the complete callback with an injected final prefix stage for its reachability control.
     *
     * @param options complete INI parser configuration
     * @param prefixChecks final invariant stage applied after the full-input checks
     * @return stateless thread-safe callback
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static CaseCheck all(@NotNull final XiniParseOptions options, @NotNull final CaseCheck prefixChecks) {
        return all(options, UnaryOperator.identity(), prefixChecks);
    }

    /**
     * Creates the complete callback with package-local diagnostic injection for runner meta-tests.
     *
     * @param options complete INI parser configuration
     * @param diagnostics transformation applied immediately before the full-input primary-code check
     * @param prefixChecks final invariant stage applied after the full-input checks
     * @return stateless thread-safe callback
     * @throws NullPointerException if an argument or transformed diagnostic list is {@code null}
     */
    @NotNull
    static CaseCheck all(@NotNull final XiniParseOptions options,
                         @NotNull final UnaryOperator<DiagnosticList> diagnostics,
                         @NotNull final CaseCheck prefixChecks) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(prefixChecks, "prefixChecks");
        return (name, input) -> {
            final XiniParse parse = IniSyntax.parse(options, input);
            lossless(name, parse, input);
            primaryCodes(name,
                    Objects.requireNonNull(diagnostics.apply(parse.diagnostics()), "diagnostics result"));
            wellFormed(parse);
            deterministic(name, options, input);
            prefixChecks.check(name, input);
        };
    }

    /**
     * Creates a callback requiring or forbidding effective errors.
     *
     * @param profile loader profile to apply
     * @param expected whether at least one error is required
     * @return stateless thread-safe callback
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    static CaseCheck errors(@NotNull final XiniProfile profile, final boolean expected) {
        Objects.requireNonNull(profile, "profile");
        return errors(XiniParseOptions.defaults().withProfile(profile), expected);
    }

    /**
     * Creates an error-mark callback using caller-selected parse options.
     *
     * @param options complete INI parser configuration
     * @param expected whether at least one error is required
     * @return stateless thread-safe callback
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    static CaseCheck errors(@NotNull final XiniParseOptions options, final boolean expected) {
        Objects.requireNonNull(options, "options");
        return (name, input) -> assertErrorMark(name, IniSyntax.hasErrors(options, input), expected);
    }

    /**
     * Computes bounded prefix endpoints without parsing the input.
     *
     * @param length non-negative UTF-16 input length
     * @return strictly increasing endpoints beginning at zero and ending at {@code length}
     * @throws IllegalArgumentException if {@code length} is negative
     */
    @NotNull
    static int[] prefixPositions(final int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must not be negative: " + length);
        }
        final int stride = length <= FULL_PREFIX_LIMIT
                ? 1
                : (int) (((long) length + FULL_PREFIX_LIMIT - 1L) / FULL_PREFIX_LIMIT);
        final int count = length == 0 ? 1 : (int) (((long) length + stride - 1L) / stride) + 1;
        final int[] positions = new int[count];
        int index = 0;
        for (long position = 0; position < length; position += stride) {
            positions[index++] = (int) position;
        }
        positions[index] = length;
        return positions;
    }

    /**
     * Applies the shared literal assertion messages for an expected error mark.
     *
     * @param name case name used in the failure message
     * @param actual whether the subject has at least one error
     * @param expected whether the case requires at least one error
     * @throws AssertionError if {@code actual} differs from {@code expected}
     */
    static void assertErrorMark(@NotNull final String name, final boolean actual, final boolean expected) {
        Objects.requireNonNull(name, "name");
        if (expected && !actual) {
            throw new AssertionError(name + ": expected at least one error");
        }
        if (!expected && actual) {
            throw new AssertionError(name + ": expected no errors");
        }
    }

    /**
     * Counts all diagnostics that lack a XINI primary code.
     *
     * @param diagnostics diagnostics to inspect
     * @return number of invalid primary codes
     */
    private static int countInvalidCodes(@NotNull final DiagnosticList diagnostics) {
        int count = 0;
        for (int index = 0; index < diagnostics.size(); index++) {
            final DiagnosticCode code = diagnostics.get(index).code();
            if (code == null || !XINI_CODE.matcher(code.id()).matches()) {
                count++;
            }
        }
        return count;
    }
}
