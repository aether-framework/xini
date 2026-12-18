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

package de.splatgames.aether.xini.model;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes structural conditional evaluation and its authority and activity invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionalEvaluationFuzzTest {

    /**
     * Bounded host and file symbol-name pool.
     */
    @NotNull
    private static final List<String> NAMES = List.of("A", "B", "C", "DEBUG", "MODE", "PROFILE", "X", "Y");

    /**
     * Errors whose severity does not depend on branch activity.
     */
    @NotNull
    private static final Set<String> NOT_DEMOTABLE = Set.of(
            "XINI0040", "XINI0210", "XINI0211", "XINI0212",
            "XINI1710", "XINI1711", "XINI1712", "XINI1713", "XINI1715");

    /**
     * Directory of committed replay inputs for the evaluation fuzz target.
     */
    @NotNull
    private static final Path INPUTS = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/ConditionalEvaluationFuzzTestInputs/"
                    + "evaluationIsTotalAndConsistent");

    /**
     * Marker placed in generated secret values to verify diagnostic redaction.
     */
    @NotNull
    private static final String SECRET_MARKER = "FuzzSecretMarker";

    @Test
    @DisplayName("committed fuzz seeds reach their named source shapes")
    void committedSeedsReachTheirNamedSourceShapes() throws IOException {
        final String chain = source(seed("chain"));
        final String definitions = source(seed("define-undef"));
        final String empty = source(seed("empty"));
        final String equality = source(seed("eq"));
        final String errorDirective = source(seed("error-directive"));
        final String guarded = source(seed("guarded"));
        final String malformed = source(seed("malformed-condition"));
        final String nested = source(seed("nested"));
        final String scripts = source(seed("scripts-in-group"));
        final String sections = source(seed("sections"));
        final String unclosed = source(seed("unclosed"));
        final String secret = source(seed("secret-diagnostic"));
        final Evaluation secretEvaluation = evaluate(secret, symbols(seed("secret-diagnostic")));

        assertAll(
                () -> assertThat(chain).contains("&& A == true && true"),
                () -> assertThat(definitions).contains("#define B 1", "#undef B"),
                () -> assertThat(empty).isEmpty(),
                () -> assertThat(equality).contains("A == true").doesNotContain("A ==\n"),
                () -> assertThat(errorDirective).contains("#error \"stop\""),
                () -> assertThat(guarded).contains("defined(A) && A == true"),
                () -> assertThat(malformed).contains("#if C ==\n"),
                () -> assertThat(nested).contains("#if true\n#if true\n", "#endif\n#endif\n"),
                () -> assertThat(scripts).contains("#if true\n#scripts allow\n#endif\n"),
                () -> assertThat(sections).contains("#if true\n[s2]\nk7 = 1\n#else\n[s2]\nk7 = 1\n#endif\n"),
                () -> assertThat(unclosed).endsWith("#if true\n"),
                () -> assertThat(secret).contains("secret k0 = [1,, " + SECRET_MARKER + "]"),
                () -> assertThat(secretEvaluation.diagnostics()).isNotEmpty(),
                () -> assertSecretTextHidden(secretEvaluation.diagnostics()));
    }

    @FuzzTest
    @Timeout(60)
    void evaluationIsTotalAndConsistent(@NotNull final FuzzedDataProvider data) {
        final byte[] remaining = data.consumeRemainingAsBytes();
        final byte[] bytes = remaining.length <= 512 ? remaining : Arrays.copyOf(remaining, 512);
        final XiniSymbols symbols = symbols(bytes);
        final String source = source(bytes);

        final Evaluation first = evaluate(source, symbols);
        final Evaluation second = evaluate(source, symbols);

        assertThat(second.active()).isEqualTo(first.active());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(first.diagnostics()).allSatisfy(diagnostic ->
                assertThat(diagnostic.code().id()).startsWith("XINI"));
        assertInactiveRanges(first.active().inactiveRanges());
        assertThat(first.entries().declarations()).allSatisfy(declaration ->
                assertThat(first.active().isActive(declaration.keySpan().start())).isTrue());
        assertThat(first.entries().inactive()).allSatisfy(declaration ->
                assertThat(first.active().isActive(declaration.keySpan().start())).isFalse());
        assertThat(first.snapshot().entries()).allSatisfy(entry ->
                assertThat(first.active().isActive(entry.winner().declaration().keySpan().start())).isTrue());
        assertDiagnosticActivity(first);
        assertDirectiveEndDiagnostics(first);
        assertSecretTextHidden(first.diagnostics());

        final XiniSymbols empty = XiniSymbols.of("Linux", "amd64", 25);
        final XiniSymbols all = XiniSymbols.builder().platform("Linux", "amd64", 25)
                .define("A").define("B").define("C").define("DEBUG")
                .define("MODE").define("PROFILE").define("X").define("Y").build();
        final XiniHeader emptyHeader = evaluate(source, empty).header();
        final XiniHeader allHeader = evaluate(source, all).header();
        assertThat(first.header().scriptRequest()).isEqualTo(emptyHeader.scriptRequest());
        assertThat(first.header().scriptRequest()).isEqualTo(allHeader.scriptRequest());
    }

    /**
     * Builds deterministic host symbols from the bounded byte prefix.
     *
     * @param bytes fuzz bytes
     * @return pinned-platform symbol table
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static XiniSymbols symbols(@NotNull final byte[] bytes) {
        final XiniSymbols.Builder builder = XiniSymbols.builder().platform("Linux", "amd64", 25);
        for (int index = 0; index < NAMES.size() && index < bytes.length; index++) {
            final String name = NAMES.get(index);
            final int selector = Byte.toUnsignedInt(bytes[index]) & 3;
            switch (selector) {
                case 1 -> builder.define(name);
                case 2 -> builder.define(name, (long) Byte.toUnsignedInt(bytes[index]));
                case 3 -> builder.define(name, "v" + Byte.toUnsignedInt(bytes[index]));
                default -> {
                    // The zero selector deliberately leaves the name undefined.
                }
            }
            if ((Byte.toUnsignedInt(bytes[index]) & 4) != 0 && selector != 0) {
                builder.overridable(name);
            }
        }
        return builder.build();
    }

    /**
     * Maps bounded bytes to conditional, directive, entry, and recovery lines.
     *
     * @param bytes fuzz bytes
     * @return source no longer than 16 KiB
     */
    @NotNull
    private static String source(@NotNull final byte[] bytes) {
        if (bytes.length == 0) {
            return "";
        }
        final StringBuilder source = new StringBuilder("#xini 1\n");
        for (int index = 0; index < bytes.length; index++) {
            final int value = Byte.toUnsignedInt(bytes[index]);
            final String name = NAMES.get((value >>> 3) % NAMES.size());
            final String key = "k" + (value & 7);
            final String line = switch (value % 25) {
                case 0 -> "#if true\n";
                case 1 -> "#if false\n";
                case 2 -> "#if " + name + "\n";
                case 3 -> "#if defined(" + name + ") && " + name + " == true && true\n";
                case 4 -> "#ifdef " + name + "\n";
                case 5 -> "#ifndef " + name + "\n";
                case 6 -> "#elif " + name + " == 1\n";
                case 7 -> "#else\n";
                case 8 -> "#endif\n";
                case 9 -> "#define " + name + "\n";
                case 10 -> "#define " + name + " 1\n";
                case 11 -> "#undef " + name + "\n";
                case 12 -> "#error \"stop\"\n";
                case 13 -> "#warning \"notice\"\n";
                case 14 -> "[s" + (value & 3) + "]\n";
                case 15 -> key + " = 1\n";
                case 16 -> "secret " + key + " = [1,, " + SECRET_MARKER + "]\n";
                case 17 -> key + " = [1,\n";
                case 18 -> key + " = ${ 1 }\n";
                case 19 -> "#scripts allow\n";
                case 20 -> "#pragma once\n";
                case 21 -> "#if 1 == \"a\"\n";
                case 22 -> "#define F(x) x\n";
                case 23 -> "#if " + name + " ==\n";
                default -> "garbage without delimiter\n";
            };
            if (source.length() + line.length() > 16_384) {
                break;
            }
            source.append(line);
        }
        return source.toString();
    }

    /**
     * Evaluates all conditional and entry products of one source.
     *
     * @param source complete source text
     * @param symbols host symbol table
     * @return immutable values observed by the oracles
     */
    @NotNull
    private static Evaluation evaluate(@NotNull final String source, @NotNull final XiniSymbols symbols) {
        final ModelLoads.Load load = ModelLoads.load("fuzz.xini", source,
                options -> options.withSymbols(symbols)
                        .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniHeader header = load.evaluator().get(XiniModelQueries.HEADER, file);
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        return new Evaluation(header, active, entries, snapshot, diagnostics);
    }

    /**
     * Reads one committed replay input without interpreting it as text.
     *
     * @param name input file name
     * @return exact input bytes
     * @throws IOException if the committed input cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        return Files.readAllBytes(INPUTS.resolve(name));
    }

    /**
     * Verifies that no diagnostic channel exposes the generated secret marker.
     *
     * @param diagnostics diagnostics to inspect
     */
    private static void assertSecretTextHidden(@NotNull final List<Diagnostic> diagnostics) {
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.message().toRawString()).doesNotContain(SECRET_MARKER);
            assertThat(diagnostic.labels()).allSatisfy(label -> {
                if (label.message() != null) {
                    assertThat(label.message().toRawString()).doesNotContain(SECRET_MARKER);
                }
            });
            assertThat(diagnostic.notes()).allSatisfy(note ->
                    assertThat(note.message().toRawString()).doesNotContain(SECRET_MARKER));
        });
    }

    /**
     * Verifies that inactive ranges are non-empty, ascending, and disjoint.
     *
     * @param ranges inactive ranges
     */
    private static void assertInactiveRanges(@NotNull final List<TextRange> ranges) {
        int previousEnd = -1;
        for (final TextRange range : ranges) {
            assertThat(range.isEmpty()).isFalse();
            assertThat(range.start()).isGreaterThanOrEqualTo(previousEnd);
            previousEnd = range.end();
        }
    }

    /**
     * Verifies directive firing and severity rules inside inactive branch bodies.
     *
     * @param evaluation evaluated products
     */
    private static void assertDiagnosticActivity(@NotNull final Evaluation evaluation) {
        for (final Diagnostic diagnostic : evaluation.diagnostics()) {
            final Span anchor = diagnostic.anchorSpan();
            if (anchor == null || evaluation.active().isActive(anchor.start())) {
                continue;
            }
            final String id = diagnostic.code().id();
            assertThat(id).isNotIn("XINI1730", "XINI1731");
            if (diagnostic.severity() == Severity.ERROR) {
                assertThat(id).isIn(NOT_DEMOTABLE);
            }
        }
    }

    /**
     * Verifies that diagnostics at the end of a conditional directive remain errors.
     *
     * <p>A directive node ends before its newline. Such an anchor must not be considered branch content merely because
     * the following branch is inactive.
     *
     * @param evaluation evaluated products
     */
    private static void assertDirectiveEndDiagnostics(@NotNull final Evaluation evaluation) {
        for (final ConditionResult condition : evaluation.active().conditions()) {
            if (!directiveIsActive(evaluation.active(), condition)) {
                continue;
            }
            final int directiveEnd = condition.directive().end();
            evaluation.diagnostics().stream()
                    .filter(diagnostic -> diagnostic.anchorSpan() != null
                            && diagnostic.anchorSpan().start() == directiveEnd)
                    .forEach(diagnostic -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR));
        }
    }

    /**
     * Reports whether all enclosing branch decisions activate a directive.
     *
     * @param active condition results of the file
     * @param condition directive-owning branch result
     * @return whether no enclosing branch excludes the directive
     */
    private static boolean directiveIsActive(@NotNull final ActiveItems active,
                                             @NotNull final ConditionResult condition) {
        int parent = condition.parent();
        while (parent >= 0) {
            final ConditionResult enclosing = active.conditions().get(parent);
            if (!enclosing.isActive()) {
                return false;
            }
            parent = enclosing.parent();
        }
        return true;
    }

    /**
     * Holds one complete conditional-evaluation observation.
     *
     * @param header script-authority facts
     * @param active branch activity and symbols
     * @param entries active and inactive declarations
     * @param snapshot resolved active entries
     * @param diagnostics complete model diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Evaluation(@NotNull XiniHeader header, @NotNull ActiveItems active,
                              @NotNull FileEntries entries, @NotNull XiniResolvedSnapshot snapshot,
                              @NotNull List<Diagnostic> diagnostics) {
    }
}
