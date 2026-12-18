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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies raw-text classification of one-name computed values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolReferencesTest {

    @Test
    @DisplayName("one defined name becomes a positioned typed host reference")
    void classifiesOneDefinedName() {
        final String source = "#xini 1\nk = ${ MAX }\n";
        final XiniSymbols symbols = XiniSymbols.builder().define("MAX", 64L).build();
        final SymbolReferences.Classification classification = classify(source, symbols);
        final SymbolReference reference = Objects.requireNonNull(classification.reference(), "reference");

        assertAll(
                () -> assertThat(reference.name()).isEqualTo("MAX"),
                () -> assertThat(reference.origin()).isEqualTo(XiniSymbols.Origin.HOST),
                () -> assertThat(reference.type()).isEqualTo(SymbolType.LONG),
                () -> assertThat(reference.nameSpan().start()).isEqualTo(15),
                () -> assertThat(reference.nameSpan().end()).isEqualTo(18),
                () -> assertThat(classification.value()).isEqualTo(
                        new XiniValue.Int(java.math.BigInteger.valueOf(64),
                                de.splatgames.aether.xini.model.type.XiniType.INT, true, "64")),
                () -> assertThat(classification.undefinedName()).isNull());
    }

    @Test
    @DisplayName("raw comments, line ends, operators and second names remain scripts")
    void textDecidesNotTokens() {
        final XiniSymbols symbols = XiniSymbols.builder().define("MAX", 64L).define("OTHER", 2L).build();
        final List<String> sources = List.of(
                "#xini 1\nk = ${ MAX // comment\n}\n",
                "#xini 1\nk = ${ MAX /*c*/ }\n",
                "#xini 1\nk = ${MAX\n}\n",
                "#xini 1\r\nk = ${\r\nMAX }\r\n",
                "#xini 1\nk = ${ MAX + 1 }\n",
                "#xini 1\nk = ${ MAX OTHER }\n");

        for (final String source : sources) {
            final SymbolReferences.Classification classification = classify(source, symbols);
            assertAll(
                    () -> assertThat(classification.reference()).isNull(),
                    () -> assertThat(classification.value()).isNull(),
                    () -> assertThat(classification.undefinedName()).isNull());
        }
    }

    @Test
    @DisplayName("reserved, malformed, non-ASCII and overlong candidates are not undefined symbols")
    void rejectsNonNames() {
        final String longName = "A".repeat(256);
        final List<String> names = List.of("true", "false", "defined", "1MAX", "a..b", "MAX.", "Ä", longName);

        for (final String name : names) {
            final SymbolReferences.Classification classification = classify(
                    "#xini 1\nk = ${" + name + "}\n", symbols());
            assertAll(
                    () -> assertThat(classification.reference()).isNull(),
                    () -> assertThat(classification.undefinedName()).isNull());
        }
    }

    @Test
    @DisplayName("an absent valid name retains exactly its source span")
    void undefinedNameCandidate() {
        final String source = "#xini 1\nk = ${\tmatch }\n";
        final SymbolReferences.Classification classification = classify(source, symbols());

        assertAll(
                () -> assertThat(classification.reference()).isNull(),
                () -> assertThat(classification.value()).isNull(),
                () -> assertThat(classification.undefinedName()).isNotNull(),
                () -> assertThat(classification.undefinedName().start()).isEqualTo(source.indexOf("match")),
                () -> assertThat(classification.undefinedName().end())
                        .isEqualTo(source.indexOf("match") + "match".length()));
    }

    @Test
    @DisplayName("symbol references validate every component and exact UTF-16 span length")
    void symbolReferenceValidation() {
        final Span span = Span.of(0, 4, 7);
        assertAll(
                () -> assertThatThrownBy(() -> new SymbolReference(
                        null, XiniSymbols.Origin.HOST, SymbolType.LONG, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> new SymbolReference(
                        "MAX", null, SymbolType.LONG, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("origin"),
                () -> assertThatThrownBy(() -> new SymbolReference(
                        "MAX", XiniSymbols.Origin.HOST, null, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("type"),
                () -> assertThatThrownBy(() -> new SymbolReference(
                        "MAX", XiniSymbols.Origin.HOST, SymbolType.LONG, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("nameSpan"),
                () -> assertThatThrownBy(() -> new SymbolReference(
                        "a..b", XiniSymbols.Origin.HOST, SymbolType.LONG, Span.of(0, 0, 4)))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("invalid symbol name"),
                () -> assertThatThrownBy(() -> new SymbolReference(
                        "MAX", XiniSymbols.Origin.HOST, SymbolType.LONG, Span.of(0, 0, 2)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("nameSpan length must equal the name UTF-16 length"));
    }

    @Test
    @DisplayName("symbol constants equal the values of their canonical literals")
    void valueEqualsCanonicalLiteral() {
        final long[] integers = {0L, 1L, -1L, Integer.MAX_VALUE, (long) Integer.MAX_VALUE + 1L,
                Integer.MIN_VALUE, (long) Integer.MIN_VALUE - 1L, Long.MAX_VALUE, Long.MIN_VALUE};
        for (final long value : integers) {
            assertThat(SymbolReferences.valueOf(SymbolValue.ofLong(value)))
                    .isEqualTo(LiteralClassifier.classify(Long.toString(value)).value());
        }
        assertAll(
                () -> assertThat(SymbolReferences.valueOf(SymbolValue.ofBool(true)))
                        .isEqualTo(LiteralClassifier.classify("true").value()),
                () -> assertThat(SymbolReferences.valueOf(SymbolValue.ofBool(false)))
                        .isEqualTo(LiteralClassifier.classify("false").value()));
        final List<String> strings = List.of("eu-1", "a\"b", "tab\there", "\u0001");
        for (final String value : strings) {
            final SymbolValue.Constant constant = SymbolValue.ofString(value);
            assertThat(SymbolReferences.valueOf(constant))
                    .isEqualTo(valueOfLiteral(constant.literal()));
        }
    }

    @Test
    @DisplayName("classification polls cancellation through long blank bodies")
    void pollsCancellation() {
        final String source = "#xini 1\nk = ${" + " ".repeat(100_000) + "MAX}\n";
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;
        final XiniDocument document = XiniDocument.parse("input.xini", source);

        assertThatThrownBy(() -> SymbolReferences.classify(computed(document), source,
                XiniSymbols.builder().define("MAX").build(), cancellation))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Classifies the only computed value in one source.
     *
     * @param source complete XINI source
     * @param symbols symbol table
     * @return classification result
     */
    @NotNull
    private static SymbolReferences.Classification classify(@NotNull final String source,
                                                             @NotNull final XiniSymbols symbols) {
        final XiniDocument document = XiniDocument.parse("input.xini", source);
        return SymbolReferences.classify(computed(document), source, symbols, Cancellation.NONE);
    }

    /**
     * Reads the value of one literal through the regular file-entry path.
     *
     * @param literal canonical literal source
     * @return inferred model value
     */
    @NotNull
    private static XiniValue valueOfLiteral(@NotNull final String literal) {
        final ModelLoads.Load load = ModelLoads.load("input.xini", "#xini 1\nk = " + literal + "\n");
        return Objects.requireNonNull(load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root())).declarations().getFirst().value(), "value");
    }

    /**
     * Returns the only computed value in one parsed document.
     *
     * @param document parsed document
     * @return computed-value view
     */
    @NotNull
    private static ComputedValueView computed(@NotNull final XiniDocument document) {
        final FileView file = Objects.requireNonNull(document.view(), "file");
        return (ComputedValueView) Objects.requireNonNull(file.rootSection(), "root section")
                .entries().getFirst().value();
    }

    /**
     * Creates an empty deterministic symbol table.
     *
     * @return empty symbols without platform built-ins
     */
    @NotNull
    private static XiniSymbols symbols() {
        return XiniSymbols.builder().build();
    }
}
