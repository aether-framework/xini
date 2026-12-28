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
package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeatureStage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.directive.FeatureDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies how a {@code #feature} line is parsed, placed and checked against the shipped feature table.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class FeatureDirectiveParseTest {

    /**
     * Verifies that a well-formed line becomes a feature directive whose view answers its three words.
     */
    @Test
    @DisplayName("a well-formed line is a feature directive with stage, name and release line")
    void wellFormedLineHasView() {
        final XiniParse parse = parse("#xini 1\n#feature preview units.nautical for 0.3 ; later\nx = 1\n");
        final FeatureDirectiveView view = Objects.requireNonNull(new FileView(parse.tree().root()).header())
                .directives().stream()
                .filter(FeatureDirectiveView.class::isInstance).map(FeatureDirectiveView.class::cast)
                .findFirst().orElseThrow();
        assertThat(view.syntax().kind()).isEqualTo(XiniKind.FEATURE_DIRECTIVE.kind());
        assertThat(view.stage()).isEqualTo(XiniFeatureStage.PREVIEW);
        assertThat(view.name()).isEqualTo("units.nautical");
        assertThat(view.releaseLine()).isEqualTo("0.3");
    }

    /**
     * Verifies each of the five grammar reasons.
     *
     * @param line the feature line
     * @param reason the expected reason
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "#feature|expected `preview` or `experimental`",
            "#feature stable units.nautical for 0.3|expected `preview` or `experimental`",
            "#feature preview|expected a feature name such as `units.nautical`",
            "#feature preview Units.Nautical for 0.3|expected a feature name such as `units.nautical`",
            "#feature preview units for 0.3|expected a feature name such as `units.nautical`",
            "#feature preview units.nautical|expected `for` and a release line such as `0.3`",
            "#feature preview units.nautical in 0.3|expected `for` and a release line such as `0.3`",
            "#feature preview units.nautical for|expected `for` and a release line such as `0.3`",
            "#feature preview units.nautical for next|expected `for` and a release line such as `0.3`",
            "#feature preview units.nautical for 0.3.1|name the release line `0.3`, not the release `0.3.1`",
            "#feature preview units.nautical for 0.3 now|unexpected text after the release line",
            "#feature preview units.nautical for 0.3;why|unexpected text after the release line",
            "#feature preview units.nautical for 0.3#why|unexpected text after the release line",
            "#feature preview units.nautical for 0.3.1;why|name the release line `0.3`, not the release `0.3.1`"
    })
    @DisplayName("a malformed line reports one of five reasons and requests nothing")
    void malformedLineHasReason(@NotNull final String line, @NotNull final String reason) {
        final XiniParse parse = parse("#xini 1\n" + line + "\n");
        assertThat(parse.diagnostics().size()).isEqualTo(1);
        final Diagnostic diagnostic = parse.diagnostics().get(0);
        assertThat(diagnostic.code().id()).isEqualTo("XINI0220");
        assertThat(diagnostic.message().toPlainString()).contains(reason);
    }

    /**
     * Verifies that the shipped table, which is empty, reports an unknown name for the running release line.
     */
    @Test
    @DisplayName("a request for the running release line names an unknown feature")
    void unknownFeature() {
        final XiniParse parse = parse("#xini 1\n#feature preview units.nautical for 0.2\n");
        assertThat(ids(parse)).containsExactly("XINI0223");
        assertThat(parse.diagnostics().get(0).message().toPlainString())
                .isEqualTo("unknown feature `units.nautical`");
        assertThat(helps(parse.diagnostics().get(0)))
                .containsExactly("only a feature that this release lists can be named; check the spelling");
        assertThat(parse.diagnostics().get(0).anchorSpan().start()).isEqualTo(8);
        assertThat(parse.diagnostics().get(0).anchorSpan().end()).isEqualTo(47);
    }

    /**
     * Verifies that a newer release line names the release it was written for.
     */
    @Test
    @DisplayName("a request for a newer release line reports the other line")
    void newerLine() {
        final XiniParse parse = parse("#xini 1\n#feature experimental units.nautical for 0.3\n");
        assertThat(ids(parse)).containsExactly("XINI0224");
        assertThat(parse.diagnostics().get(0).message().toPlainString())
                .isEqualTo("this `#feature` line is for XINI 0.3; this is XINI 0.2");
        assertThat(helps(parse.diagnostics().get(0)))
                .containsExactly("this file was written for XINI 0.3; load it with a release of line 0.3");
    }

    /**
     * Verifies that an older line with a name nobody knows is treated as a misspelling.
     */
    @Test
    @DisplayName("an older line with an unknown name reports the unknown name")
    void olderLineUnknownName() {
        assertThat(ids(parse("#xini 1\n#feature preview units.nautical for 0.1\n"))).containsExactly("XINI0223");
    }

    /**
     * Verifies the placement rules.
     */
    @Test
    @DisplayName("a feature line stands in the header, outside groups, once per name and at most 32 times")
    void placement() {
        assertThat(ids(parse("#xini 1\nx = 1\n#feature preview a.b for 0.2\n"))).containsExactly("XINI0210");
        assertThat(ids(parse("#xini 1\n#if defined(A)\n#feature preview a.b for 0.2\n#endif\n")))
                .containsExactly("XINI0211");
        assertThat(ids(parse("#xini 1\n#feature preview a.b for 0.3\n#feature experimental a.b for 0.3\n")))
                .containsExactly("XINI0224", "XINI0212");
        final StringBuilder many = new StringBuilder("#xini 1\n");
        for (int index = 0; index < 33; index++) {
            many.append("#feature preview a.f").append((char) ('a' + index % 26)).append(index / 26 == 0 ? "" : "x")
                    .append(" for 0.3\n");
        }
        final List<String> codes = ids(parse(many.toString()));
        assertThat(codes).hasSize(33);
        assertThat(codes.subList(0, 32)).containsOnly("XINI0224");
        assertThat(codes.getLast()).isEqualTo("XINI0229");
    }

    /**
     * Verifies the help of the reserved preview directive and that the unsafe directive keeps its help.
     */
    @Test
    @DisplayName("#preview points at #feature and #unsafe stays reserved")
    void reservedHelp() {
        final XiniParse parse = parse("#xini 1\n#preview x\n#unsafe y\n");
        assertThat(ids(parse)).containsExactly("XINI0221", "XINI0221");
        assertThat(helps(parse.diagnostics().get(0)))
                .containsExactly("write `#feature preview <name> for <release line>`");
        assertThat(helps(parse.diagnostics().get(1)))
                .containsExactly("remove the line; this XINI version does not support it");
    }

    /**
     * Verifies that {@code #experimental} is a near miss of {@code #feature} from language version 1.1 on, however
     * documentation comments are set.
     */
    @Test
    @DisplayName("#experimental is a near miss of #feature from language version 1.1")
    void experimentalNearMiss() {
        final XiniParse newer = parse("#xini 1.1\n#experimental units.nautical\n");
        assertThat(ids(newer)).containsExactly("XINI0230");
        assertThat(newer.diagnostics().get(0).message().toPlainString()).contains("`#feature`");
        assertThat(ids(parse("#xini 1\n#experimental units.nautical\n"))).isEmpty();
        assertThat(ids(parse("#experimental units.nautical\n"))).doesNotContain("XINI0230");
        assertThat(ids(XiniLanguage.xini(XiniParseOptions.defaults().withDocComments(true))
                .parse(unit("#xini 1\n#experimental units.nautical\n")))).isEmpty();
        assertThat(ids(XiniLanguage.library().parse(unit("#xini 1\n#experimental units.nautical\n"))))
                .doesNotContain("XINI0230");
        assertThat(ids(XiniLanguage.library().parse(unit("#xini 1.1\n#experimental units.nautical\n"))))
                .contains("XINI0230");
        assertThat(ids(parse("#xini 1.1\n#experimental: on\n#experimentally\n"))).isEmpty();
    }

    /**
     * Verifies that the warning stands where a directive can stand: at the head of a line, outside values and scripts.
     */
    @Test
    @DisplayName("#experimental is reported between entries and not inside a value or a script")
    void experimentalPlacement() {
        assertThat(ids(parse("#xini 1.1\n[s]\nk=1\n  #experimental a\n[t]\n#experimental b\n")))
                .containsExactly("XINI0230", "XINI0230");
        assertThat(ids(parse("#xini 1.1\nk = [1,\n#experimental a\n 2]\n"))).doesNotContain("XINI0230");
        assertThat(ids(parse("#xini 1.1\nscript {\n#experimental a\n}\n"))).doesNotContain("XINI0230");
    }

    /**
     * Verifies that many {@code #experimental} lines behind a long first line do not scan that line again for each of
     * them.
     */
    @Test
    @DisplayName("#experimental lines behind a long first line parse in linear time")
    void experimentalNearMissIsLinear() {
        final String text = "#!" + "x".repeat(1_000_000) + "\n#xini 1.1\n" + "#experimental foo\n".repeat(20_000);

        final XiniParse parsed = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> parse(text));

        assertThat(parsed.diagnostics()).hasSize(20_000)
                .allSatisfy(diagnostic -> assertThat(diagnostic.code().id()).isEqualTo("XINI0230"));
    }

    /**
     * Verifies that the reserved directives of version 1.1 say from which version they have a function.
     */
    @Test
    @DisplayName("#elifdef before 1.1 names the version from which it has a function")
    void elifdefNamesItsVersion() {
        assertThat(parse("#xini 1\n#ifdef A\n#elifdef B\n#endif\n").diagnostics())
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("`#elifdef` is reserved and has no function before language version 1.1");
    }

    /**
     * Parses text at XINI level with default options.
     *
     * @param text complete text
     * @return the parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini().parse(unit(text));
    }

    /**
     * Creates one standalone unit.
     *
     * @param text complete text
     * @return the unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.xini", text));
    }

    /**
     * Returns the codes of a parse in order.
     *
     * @param parse the parse
     * @return the code ids
     */
    @NotNull
    private static List<String> ids(@NotNull final XiniParse parse) {
        return parse.diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns the plain texts of the notes of one diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return the note texts
     */
    @NotNull
    private static List<String> helps(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(note -> note.message().toPlainString()).toList();
    }
}
