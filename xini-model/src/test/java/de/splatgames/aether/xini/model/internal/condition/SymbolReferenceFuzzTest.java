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

package de.splatgames.aether.xini.model.internal.condition;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes symbol-reference classification against an independent raw-text shape oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SymbolReferenceFuzzTest {

    /**
     * Input alphabet containing names, blanks and script-only syntax.
     */
    @NotNull
    private static final char[] ALPHABET = "MAX_1.foo \t/*\ntrue+\r".toCharArray();

    @FuzzTest
    @Timeout(60)
    void classificationIsTotalAndConsistent(@NotNull final FuzzedDataProvider data) {
        final byte[] remaining = data.consumeRemainingAsBytes();
        final byte[] bytes = remaining.length <= 512 ? remaining : Arrays.copyOf(remaining, 512);
        final String body = body(bytes);
        final String source = "#xini 1\n#define MAX 64\nk = ${" + body + "}\n";
        final ModelLoads.Load load = ModelLoads.load("input.xini", source);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, file);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final Declaration declaration = entries.declarations().getFirst();
        final SymbolReference reference = entries.symbolReference(declaration);
        final String candidate = candidate(body);
        final boolean defined = candidate != null && active.symbols().isDefined(candidate);
        final long generated = longValue(bytes);

        assertAll(
                () -> assertThat(reference != null).isEqualTo(defined),
                () -> assertThat(declaration.value() instanceof XiniValue.Script).isEqualTo(!defined),
                () -> {
                    if (reference != null) {
                        assertThat(reference.name()).isEqualTo(candidate);
                        assertThat(active.symbols().isDefined(reference.name())).isTrue();
                    }
                },
                () -> assertThat(warningCount(load, "XINI1727"))
                        .isEqualTo(candidate != null && !defined ? 1L : 0L),
                () -> assertThat(warningCount(load, "XINI2015")).isEqualTo(defined ? 0L : 1L),
                () -> assertThat(SymbolReferences.valueOf(SymbolValue.ofLong(generated)))
                        .isEqualTo(LiteralClassifier.classify(Long.toString(generated)).value()));
    }

    @Test
    @DisplayName("committed seeds reach the symbol-reference shapes their names describe")
    void committedSeedsReachNamedShapes() throws IOException {
        assertAll(
                () -> assertThat(body(seed("defined-shape"))).isEqualTo("MAX"),
                () -> assertThat(body(seed("blank-and-name"))).isEqualTo(" MAX\t"),
                () -> assertThat(body(seed("comment-and-line"))).isEqualTo("MAX // f\n"),
                () -> assertThat(body(seed("script-shape"))).isEqualTo("MAX + 1"));
    }

    /**
     * Maps arbitrary bytes to a bounded source-safe body alphabet while reserving one byte for a carriage return.
     *
     * @param bytes fuzz input
     * @return computed-value body
     */
    @NotNull
    private static String body(@NotNull final byte[] bytes) {
        final StringBuilder result = new StringBuilder(bytes.length);
        for (final byte value : bytes) {
            final int index = Byte.toUnsignedInt(value);
            result.append(index == 255 ? ALPHABET[ALPHABET.length - 1] : ALPHABET[index % (ALPHABET.length - 1)]);
        }
        return result.toString();
    }

    /**
     * Independently recognizes a body that is a valid symbol name after only horizontal blanks are removed.
     *
     * @param body raw computed-value body
     * @return valid name, or {@code null}
     */
    @Nullable
    private static String candidate(@NotNull final String body) {
        int start = 0;
        int end = body.length();
        while (start < end && (body.charAt(start) == ' ' || body.charAt(start) == '\t')) {
            start++;
        }
        while (end > start && (body.charAt(end - 1) == ' ' || body.charAt(end - 1) == '\t')) {
            end--;
        }
        final String trimmed = body.substring(start, end);
        return XiniSymbols.isValidName(trimmed) ? trimmed : null;
    }

    /**
     * Folds up to eight input bytes into one signed long.
     *
     * @param bytes fuzz input
     * @return generated signed value
     */
    private static long longValue(@NotNull final byte[] bytes) {
        long result = 0L;
        for (int index = 0; index < bytes.length && index < Long.BYTES; index++) {
            result = result << Byte.SIZE | Byte.toUnsignedLong(bytes[index]);
        }
        return result;
    }

    /**
     * Reads one committed seed beside the fuzz target.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     * @throws NullPointerException if the named resource is absent
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "SymbolReferenceFuzzTestInputs/classificationIsTotalAndConsistent/" + name;
        try (InputStream input = Objects.requireNonNull(
                SymbolReferenceFuzzTest.class.getResourceAsStream(resource), "seed " + name)) {
            return input.readAllBytes();
        }
    }

    /**
     * Counts diagnostics with one wire code after a complete model check.
     *
     * @param load load fixture
     * @param code wire code
     * @return matching diagnostic count
     */
    private static long warningCount(@NotNull final ModelLoads.Load load, @NotNull final String code) {
        final List<de.splatgames.aether.nodes.diagnostic.Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        return diagnostics.stream().filter(diagnostic -> diagnostic.code().id().equals(code)).count();
    }
}
