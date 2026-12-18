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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests coordinate-preserving secret masking and conservative source-map replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenderMapsTest {

    @Test
    @DisplayName("masking preserves line terminators, UTF-16 length and code-point columns")
    void maskPreservesLineTerminatorsUtf16LengthAndCodePointColumns() {
        final String source = "a\r\n😀z";
        final String masked = RenderMaps.mask(source, List.of(TextRange.of(0, source.length())));
        assertAll(
                () -> assertThat(masked).hasSameSizeAs(source),
                () -> assertThat(masked.substring(1, 3)).isEqualTo("\r\n"),
                () -> assertThat(masked.codePointAt(3)).isEqualTo(RenderMaps.ASTRAL_MASK),
                () -> assertThat(masked.codePointCount(0, masked.length()))
                        .isEqualTo(source.codePointCount(0, source.length())),
                () -> assertThat(masked).endsWith("*"));
    }

    @Test
    @DisplayName("astral masking preserves the real code-point column of a later label")
    void astralMaskingPreservesTheRealCodePointColumnOfALaterLabel() {
        final String text = "secret k = \"😀x\" ; c\n";
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("astral.xini", text));
        final SourceMap masked = RenderMaps.replay(real, Map.of(unit.id(), List.of(unit.span(12, 15))));
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "missing")))
                .primary(unit.span(19, 20), "comment").build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));
        final HumanRenderer renderer = HumanRenderer.forTesting();
        final String realRendering = renderer.renderToString(diagnostics, real);
        final String maskedRendering = renderer.renderToString(
                diagnostics, java.util.Objects.requireNonNull(masked));

        assertAll(
                () -> assertThat(realRendering).contains("astral.xini:1:19").contains("😀x"),
                () -> assertThat(maskedRendering).contains("astral.xini:1:19").doesNotContain("😀x"));
    }

    @Test
    @DisplayName("a range boundary inside a surrogate pair widens to the whole pair")
    void rangeBoundaryInsideSurrogatePairWidensToTheWholePair() {
        final String source = "a😀b";
        final String masked = RenderMaps.mask(source, List.of(TextRange.of(2, 3)));
        assertAll(
                () -> assertThat(masked).hasSameSizeAs(source),
                () -> assertThat(masked.charAt(0)).isEqualTo('a'),
                () -> assertThat(masked.codePointAt(1)).isEqualTo(RenderMaps.ASTRAL_MASK),
                () -> assertThat(masked.charAt(3)).isEqualTo('b'));
    }

    @Test
    @DisplayName("replay observes cancellation through an odd-offset run of surrogate pairs")
    void replayObservesCancellationThroughAnOddOffsetRunOfSurrogatePairs() {
        final String text = "x" + "😀".repeat(2_000);
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("astral-run.xini", text));
        final AtomicInteger polls = new AtomicInteger();
        // Eight polls reach the first text offset; the ninth proves that the odd-offset walk polls again.
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 9;

        assertThatThrownBy(() -> RenderMaps.replay(
                real, Map.of(unit.id(), List.of(unit.span())), cancellation))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("replay shares unchanged text and copies remaps and origins")
    void replaySharesUnchangedTextAndCopiesRemapsAndOrigins() {
        final SourceMap real = SourceMap.create();
        final SourceText rootText = SourceText.of("root.xini", "include db\n", 3);
        final SourceUnit root = real.addRoot(rootText, ResourceId.virtual("root"));
        final SourceText includedText = SourceText.of("db.xini", "secret = value\n");
        final SourceUnit included = real.addIncluded(root.span(0, 7), includedText, ResourceId.virtual("db"));
        final LineRemap remap = new LineRemap(8, 20, "shown.xini");
        real.setLineRemaps(included.id(), List.of(remap));
        final Span secret = included.span(9, 14);

        final SourceMap masked = RenderMaps.replay(real, Map.of(included.id(), List.of(secret)));

        assertThat(masked).isNotNull();
        final SourceMap replayed = java.util.Objects.requireNonNull(masked);
        assertAll(
                () -> assertThat(replayed.limits()).isSameAs(real.limits()),
                () -> assertThat(replayed.unit(root.id()).text()).isSameAs(rootText),
                () -> assertThat(replayed.unit(included.id()).text()).isNotSameAs(includedText),
                () -> assertThat(replayed.unit(included.id()).text().bomLength()).isZero(),
                () -> assertThat(replayed.unit(included.id()).origin()).isEqualTo(included.origin()),
                () -> assertThat(replayed.unit(included.id()).origin())
                        .isInstanceOf(SourceOrigin.Included.class),
                () -> assertThat(replayed.lineRemaps(included.id())).containsExactly(remap),
                () -> assertThat(replayed.unit(included.id()).text().asString()).isEqualTo("secret = *****\n"));
    }

    @Test
    @DisplayName("replay refuses an interning identifier collision created by masking")
    void replayRefusesWhenMaskingCreatesAnInterningIdCollision() {
        final SourceMap real = SourceMap.create();
        final SourceUnit first = real.addRoot(SourceText.of("same.xini", "secret"));
        real.addRoot(SourceText.of("same.xini", "******"));
        final Map<SourceId, List<Span>> ranges = Map.of(first.id(), List.of(first.span()));
        assertThat(RenderMaps.replay(real, ranges)).isNull();
    }

    @Test
    @DisplayName("replay refuses unsupported origins and mismatched span keys")
    void replayRefusesUnsupportedOriginsAndMismatchedSpanKeys() {
        final SourceMap syntheticMap = SourceMap.create();
        final SourceUnit synthetic = syntheticMap.addSynthetic(
                SourceText.of("generated", "x"), "generated", null);
        final SourceMap roots = SourceMap.create();
        final SourceUnit first = roots.addRoot(SourceText.of("a", "a"));
        final SourceUnit second = roots.addRoot(SourceText.of("b", "b"));
        assertAll(
                () -> assertThat(RenderMaps.replay(syntheticMap, Map.of(synthetic.id(), List.of()))).isNull(),
                () -> assertThat(RenderMaps.replay(roots, Map.of(first.id(), List.of(second.span())))).isNull());
    }
}
