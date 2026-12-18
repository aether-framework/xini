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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies binding of inferred findings to positioned, bounded and secret-safe diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueReportsTest {

    @Test
    @DisplayName("bare composite text binds its exact source span")
    void emitsBareElement() {
        final DiagnosticList diagnostics = emit(infer("tags = [alpha]"), false, 10);
        final Diagnostic diagnostic = diagnostics.get(0);

        assertAll(
                () -> assertThat(diagnostics).hasSize(1),
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI1011"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("bare text `alpha` is not allowed in a list or map; quote it"),
                () -> assertThat(diagnostic.anchorSpan().range().start()).isEqualTo(8),
                () -> assertThat(diagnostic.anchorSpan().range().end()).isEqualTo(13));
    }

    @Test
    @DisplayName("secret source text and literal repairs are always masked")
    void masksSecretArguments() {
        final DiagnosticList bare = emit(infer("x = [password]"), true, 10);
        final DiagnosticList literal = emit(ValueInference.inferBare("True", 0), true, 10);
        final String combined = bare.get(0).message().toPlainString() + literal.get(0).message().toPlainString();

        assertAll(
                () -> assertThat(combined).contains(XiniValue.MASK),
                () -> assertThat(combined).doesNotContain("password").doesNotContain("True").doesNotContain("true"));
    }

    @Test
    @DisplayName("secret literal diagnostics mask inferred details and escape notes")
    void masksSecretLiteralDetailsAndEscapeNotes() {
        final Diagnostic number = emit(ValueInference.inferBare("99999999999999999999999", 0), true, 10).get(0);
        final Diagnostic unit = emit(ValueInference.inferBare("1.5B", 0), true, 10).get(0);
        final Diagnostic date = emit(ValueInference.inferBare("2024-13-45", 0), true, 10).get(0);
        final Diagnostic escape = emit(infer("x = \"a\\u{110000}b\""), true, 10).get(0);

        assertAll(
                () -> assertThat(number.message().toPlainString()).contains("***").doesNotContain("an integer"),
                () -> assertThat(unit.message().toPlainString()).contains("***").doesNotContain("bytes"),
                () -> assertThat(date.message().toPlainString()).contains("***").doesNotContain("date"),
                () -> assertThat(escape.notes()).isEmpty());
    }

    @Test
    @DisplayName("secret composite diagnostics mask bare elements and duplicate keys")
    void masksAllCompositeSourceArguments() {
        final String marker = "secret-marker-4d9c";
        final Diagnostic bare = emit(infer("x = [" + marker + "]"), true, 10).get(0);
        final Diagnostic duplicate = emit(infer("x = { \"" + marker + "\" = 1, '" + marker
                + "' = 2 }"), true, 10).get(0);

        assertAll(
                () -> assertThat(bare.message().toPlainString()).contains(XiniValue.MASK).doesNotContain(marker),
                () -> assertThat(duplicate.message().toPlainString()).contains(XiniValue.MASK).doesNotContain(marker),
                () -> assertThat(bare.message().toPlainString()).doesNotContain("secret-marker"),
                () -> assertThat(duplicate.message().toPlainString()).doesNotContain("secret-marker"));
    }

    @Test
    @DisplayName("type mismatch and duplicate key diagnostics carry fixed secondary labels")
    void emitsRelatedRanges() {
        final Diagnostic mismatch = emit(infer("x = [1, true]"), false, 10).get(0);
        final Diagnostic duplicate = emit(infer("x = { \"a\" = 1, 'a' = 2 }"), false, 10).get(0);

        assertAll(
                () -> assertThat(mismatch.code().id()).isEqualTo("XINI1012"),
                () -> assertThat(mismatch.labels()).filteredOn(label -> label.message() != null)
                        .extracting(label -> label.message().toPlainString()).contains("the first element"),
                () -> assertThat(duplicate.code().id()).isEqualTo("XINI1013"),
                () -> assertThat(duplicate.labels()).filteredOn(label -> label.message() != null)
                        .extracting(label -> label.message().toPlainString()).contains("first defined here"));
    }

    @Test
    @DisplayName("escape variants share XINI1001 with fixed repair notes")
    void emitsEscapeDiagnostics() {
        final Diagnostic diagnostic = emit(infer("x = \"\\u{110000}\""), false, 10).get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI1001"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the largest code point is `10FFFF`"));
    }

    @Test
    @DisplayName("reserved interpolation escape is intentionally silent")
    void suppressesInterpolationFinding() {
        final DiagnosticList diagnostics = emit(infer("x = \"a\\{b\""), false, 10);

        assertThat(diagnostics).isEmpty();
    }

    @Test
    @DisplayName("emission honors its occurrence limit")
    void honorsLimit() {
        final InferredValue inferred = infer("x = [a, b, c]");
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThat(ValueReports.emit(
                        diagnostics, SourceId.of(0), inferred, null, 0, 2)).isEqualTo(2),
                () -> assertThat(diagnostics.finish()).hasSize(2));
    }

    @Test
    @DisplayName("caller limits do not attach inference truncation notes")
    void omitsTruncationNoteWhenLimitStopsBeforeLastFinding() {
        final StringBuilder text = new StringBuilder("x = [");
        for (int index = 0; index < ValueInference.MAX_FINDINGS + 1; index++) {
            if (index != 0) {
                text.append(',');
            }
            text.append('a');
        }
        text.append(']');

        final DiagnosticList diagnostics = emit(infer(text.toString()), false, 1);

        assertAll(
                () -> assertThat(diagnostics).hasSize(1),
                () -> assertThat(diagnostics.get(0).notes()).isEmpty());
    }

    @Test
    @DisplayName("a silent final retained finding leaves the truncation note on the last emission")
    void attachesTruncationNoteBeforeSilentFinalFinding() {
        final StringBuilder text = new StringBuilder("x = [");
        for (int index = 0; index < ValueInference.MAX_FINDINGS - 1; index++) {
            if (index != 0) {
                text.append(',');
            }
            text.append("alpha");
        }
        text.append(", \"\\{\", beta]");

        final InferredValue inferred = infer(text.toString());
        final DiagnosticList diagnostics = emit(inferred, false, ValueInference.MAX_FINDINGS);

        assertAll(
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(diagnostics).hasSize(ValueInference.MAX_FINDINGS - 1),
                () -> assertThat(diagnostics.get(diagnostics.size() - 1).notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("further findings in this value are not shown"));
    }

    @Test
    @DisplayName("decoder truncation is attached to the final retained diagnostic")
    void reportsTruncation() {
        final InferredValue inferred = infer("x = [\"\\q\\q\\q\\q\\q\\q\\q\\q\\q\"]");
        final DiagnosticList diagnostics = emit(inferred, false, 20);

        assertAll(
                () -> assertThat(inferred.findingsTruncated()).isTrue(),
                () -> assertThat(diagnostics).hasSize(8),
                () -> assertThat(diagnostics.get(7).notes()).extracting(note -> note.message().toPlainString())
                        .contains("further findings in this value are not shown"));
    }

    @NotNull
    private static DiagnosticList emit(@NotNull final InferredValue inferred, final boolean secret, final int limit) {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span secretKey = secret ? Span.of(SourceId.of(0), 0, 1) : null;
        ValueReports.emit(diagnostics, SourceId.of(0), inferred, secretKey, 0, limit);
        return diagnostics.finish();
    }

    @NotNull
    private static InferredValue infer(@NotNull final String line) {
        final FileView file = new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", line + "\n"))).tree().root());
        final ValueView value = file.rootSection().entries().getFirst().value();
        if (value == null) {
            throw new AssertionError("test entry has no value");
        }
        return ValueInference.infer(value);
    }
}
