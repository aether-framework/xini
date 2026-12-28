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
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests fixed-width secret masking, the translation of offsets behind a placeholder and conservative replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenderMapsTest {

    @Test
    @DisplayName("a range becomes one fixed placeholder, its line breaks empty lines and its leading blanks stay")
    void rangeBecomesOneFixedPlaceholder() {
        final String source = "a\r\n😀z";
        assertAll(
                () -> assertThat(RenderMaps.mask(source, List.of(TextRange.of(0, source.length()))))
                        .isEqualTo("***\n"),
                () -> assertThat(RenderMaps.mask("k = \"a\rb\nc\r\nd\" x", List.of(TextRange.of(3, 14))))
                        .isEqualTo("k = ***\n\n\n x"),
                () -> assertThat(RenderMaps.mask("k =\t abc", List.of(TextRange.of(3, 8)))).isEqualTo("k =\t ***"),
                () -> assertThat(RenderMaps.mask("k =  ", List.of(TextRange.of(3, 5)))).isEqualTo("k =  "),
                () -> assertThat(RenderMaps.mask("k = ab", List.of(TextRange.of(3, 6)))).isEqualTo("k = ***"),
                () -> assertThat(RenderMaps.mask("k = x ; l = yyyyyyyyyyyyyyyyyyyy",
                        List.of(TextRange.of(4, 5), TextRange.of(12, 32)))).isEqualTo("k = *** ; l = ***"),
                () -> assertThat(RenderMaps.mask("k = ab", List.of(TextRange.of(4, 5), TextRange.of(5, 6))))
                        .isEqualTo("k = ***"),
                () -> assertThat(RenderMaps.mask("k = ab", List.of(TextRange.of(4, 4)))).isEqualTo("k = ab"));
    }

    @Test
    @DisplayName("offsets in front of a placeholder stay, inside it snap to it and behind it move")
    void offsetsMoveAroundThePlaceholder() {
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("shift.xini", "k = hunter2 x"));
        final RenderMaps.Replay replay = Objects.requireNonNull(
                RenderMaps.replay(real, Map.of(unit.id(), List.of(unit.span(4, 11)))));
        final MaskShift shift = Objects.requireNonNull(replay.shifts().get(unit.id()));
        assertAll(
                () -> assertThat(replay.map().unit(unit.id()).text().asString()).isEqualTo("k = *** x"),
                () -> assertThat(shift.start(2)).isEqualTo(2),
                () -> assertThat(shift.start(4)).isEqualTo(4),
                () -> assertThat(shift.start(6)).isEqualTo(4),
                () -> assertThat(shift.start(11)).isEqualTo(7),
                () -> assertThat(shift.start(12)).isEqualTo(8),
                () -> assertThat(shift.end(4)).isEqualTo(4),
                () -> assertThat(shift.end(6)).isEqualTo(7),
                () -> assertThat(shift.end(11)).isEqualTo(7),
                () -> assertThat(shift.end(13)).isEqualTo(9),
                () -> assertThat(shift.span(unit.span(0, 13))).isEqualTo(unit.span(0, 9)));
    }

    @Test
    @DisplayName("a label behind a secret moves with it, so the caret stays under its text in the masked line")
    void labelBehindASecretMovesWithIt() {
        final String text = "secret k = \"😀xyz\" ; c\n";
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("astral.xini", text));
        final RenderMaps.Replay masked = Objects.requireNonNull(
                RenderMaps.replay(real, Map.of(unit.id(), List.of(unit.span(12, 17)))));
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "missing")))
                .primary(unit.span(20, 21), "comment").build();
        final HumanRenderer renderer = HumanRenderer.forTesting();
        final String realRendering = renderer.renderToString(DiagnosticList.of(List.of(diagnostic)), real);
        final Diagnostic moved = MaskShift.of(diagnostic, masked.shifts());
        final String maskedRendering = renderer.renderToString(DiagnosticList.of(List.of(moved)), masked.map());

        // the facade itself never reports this place: HiddenPlaces moves a place behind a secret to the value start
        assertAll(
                () -> assertThat(realRendering).contains("😀xyz"),
                () -> assertThat(moved.labels().getFirst().span()).isEqualTo(unit.span(18, 19)),
                () -> assertThat(maskedRendering).contains("\"***\" ; c").doesNotContain("😀xyz"));
    }

    @Test
    @DisplayName("a secret over several lines becomes one placeholder and empty lines, so every line keeps its number")
    void multiLineSecretKeepsLaterLineNumbers() {
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("lines.xini", "a = x\ny\nz\nb = 1\n"));
        final RenderMaps.Replay replay = Objects.requireNonNull(
                RenderMaps.replay(real, Map.of(unit.id(), List.of(unit.span(4, 9)))));
        final PresumedPosition later = replay.map().presumedPosition(unit.id(), 10, ColumnUnit.CODE_POINT);
        assertAll(
                () -> assertThat(replay.map().unit(unit.id()).text().asString())
                        .isEqualTo("a = ***\n\n\nb = 1\n"),
                () -> assertThat(replay.map().lineRemaps(unit.id())).isEmpty(),
                () -> assertThat(later.line()).isEqualTo(4),
                () -> assertThat(later.column()).isEqualTo(1));
    }

    @Test
    @DisplayName("a range boundary inside a surrogate pair widens to the whole pair")
    void rangeBoundaryInsideSurrogatePairWidensToTheWholePair() {
        assertThat(RenderMaps.mask("a😀b", List.of(TextRange.of(2, 3)))).isEqualTo("a***b");
    }

    @Test
    @DisplayName("replay observes cancellation while it masks")
    void replayObservesCancellationWhileItMasks() {
        final String text = "x" + "😀".repeat(2_000);
        final SourceMap real = SourceMap.create();
        final SourceUnit unit = real.addRoot(SourceText.of("astral-run.xini", text));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 7;

        assertThatThrownBy(() -> RenderMaps.replay(
                real, Map.of(unit.id(), List.of(unit.span())), cancellation))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("replay shares unchanged text, copies origins and moves remaps behind a placeholder")
    void replaySharesUnchangedTextAndCopiesRemapsAndOrigins() {
        final SourceMap real = SourceMap.create();
        final SourceText rootText = SourceText.of("root.xini", "include db\n", 3);
        final SourceUnit root = real.addRoot(rootText, ResourceId.virtual("root"));
        final SourceText includedText = SourceText.of("db.xini", "secret = value\n");
        final SourceUnit included = real.addIncluded(root.span(0, 7), includedText, ResourceId.virtual("db"));
        final LineRemap remap = new LineRemap(8, 20, "shown.xini");
        real.setLineRemaps(included.id(), List.of(remap, new LineRemap(14, 30, null)));
        final Span secret = included.span(9, 14);

        final RenderMaps.Replay masked = RenderMaps.replay(real, Map.of(included.id(), List.of(secret)));

        assertThat(masked).isNotNull();
        final SourceMap replayed = Objects.requireNonNull(masked).map();
        assertAll(
                () -> assertThat(replayed.limits()).isSameAs(real.limits()),
                () -> assertThat(replayed.unit(root.id()).text()).isSameAs(rootText),
                () -> assertThat(replayed.unit(included.id()).text()).isNotSameAs(includedText),
                () -> assertThat(replayed.unit(included.id()).text().bomLength()).isZero(),
                () -> assertThat(replayed.unit(included.id()).origin()).isEqualTo(included.origin()),
                () -> assertThat(replayed.unit(included.id()).origin())
                        .isInstanceOf(SourceOrigin.Included.class),
                () -> assertThat(replayed.lineRemaps(included.id()))
                        .containsExactly(remap, new LineRemap(12, 30, null)),
                () -> assertThat(replayed.unit(included.id()).text().asString()).isEqualTo("secret = ***\n"));
    }

    @Test
    @DisplayName("replay refuses an interning identifier collision created by masking")
    void replayRefusesWhenMaskingCreatesAnInterningIdCollision() {
        final SourceMap real = SourceMap.create();
        final SourceUnit first = real.addRoot(SourceText.of("same.xini", "secret"));
        real.addRoot(SourceText.of("same.xini", "***"));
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
