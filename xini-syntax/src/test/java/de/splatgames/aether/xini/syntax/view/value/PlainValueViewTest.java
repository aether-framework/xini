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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies raw and unquoted plain-value access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlainValueViewTest {

    @Test
    @DisplayName("only one matching enclosing quote pair is removed")
    void stripsOneMatchingPair() {
        final FileView file = new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(SourceText.of(
                "test.ini", "a=\"x\" \"y\"\nq=\"\ne=\"\"\nv='a\"\n"))).tree().root());
        final PlainValueView a = value(file, 0);
        final PlainValueView q = value(file, 1);
        final PlainValueView e = value(file, 2);
        final PlainValueView v = value(file, 3);

        assertThat(a.rawText()).isEqualTo("\"x\" \"y\"");
        assertThat(a.isQuoted()).isTrue();
        assertThat(a.unquotedText()).isEqualTo("x\" \"y");
        assertThat(q.isQuoted()).isFalse();
        assertThat(e.unquotedText()).isEmpty();
        assertThat(v.isQuoted()).isFalse();
        assertThat(a.toString()).doesNotContain("x");
    }

    @Test
    @DisplayName("continuation lines are returned in a fresh unmodifiable list")
    void continuationLinesIsANewUnmodifiableList() {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER);
        final FileView continuedFile = new FileView(XiniLanguage.ini(options).parse(SourceUnit.standalone(
                SourceText.of("test.ini", "[s]\na=1\n b\n c\n"))).tree().root());
        final PlainValueView continued = (PlainValueView) continuedFile.sections().get(0).entries().get(0).value();
        final PlainValueView plain = value(new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(
                SourceText.of("test.ini", "a=1\n"))).tree().root()), 0);

        assertThat(continued.isContinued()).isTrue();
        assertThat(continued.continuationLines()).hasSize(2).isNotSameAs(continued.continuationLines());
        assertThatThrownBy(() -> continued.continuationLines().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(plain.isContinued()).isFalse();
        assertThat(plain.continuationLines()).isEmpty();
        assertThat(plain.continuationLines()).isNotSameAs(plain.continuationLines());
    }

    @Test
    @DisplayName("an uncontinued value retains its exact token text")
    void rawTextOfAnUncontinuedValueIsTheTokenText() {
        final PlainValueView value = value(new FileView(XiniLanguage.ini().parse(SourceUnit.standalone(
                SourceText.of("test.ini", "a=one two\n"))).tree().root()), 0);

        assertThat(value.rawText()).isEqualTo("one two");
    }

    @Test
    @DisplayName("a tokenless continuation contributes its joining line feed")
    void rawTextHandlesATokenlessContinuation() {
        final PlainValueView value = new PlainValueView(SyntaxTree.detached(GreenNode.of(
                XiniKind.PLAIN_VALUE.kind(),
                List.of(GreenNode.of(XiniKind.VALUE_CONTINUATION.kind(), List.of())))).root());

        assertThat(value.rawText()).isEqualTo("\n");
    }

    @Test
    @DisplayName("a continuation stops before text covered by the token-limit error")
    void rawTextExcludesTokenLimitErrorTextFromContinuation() {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(11));
        final FileView file = new FileView(XiniLanguage.ini(options).parse(SourceUnit.standalone(SourceText.of(
                "test.ini", "[s]\na = 1\n  b\n  c d e f g h\nq=2\nr=3\n"))).tree().root());
        final PlainValueView value = (PlainValueView) file.sections().get(0).entries().get(0).value();

        assertThat(value.rawText()).isEqualTo("1\n");
    }

    @Test
    @DisplayName("a token-limit error excludes the preceding continuation blanks")
    void rawTextTrimsContinuationBlanksBeforeATokenLimitError() {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(13));
        final FileView file = new FileView(XiniLanguage.ini(options).parse(SourceUnit.standalone(SourceText.of(
                "test.ini", "[s]\na = 1\n  x y  \n  z\n"))).tree().root());
        final PlainValueView value = (PlainValueView) file.sections().get(0).entries().get(0).value();

        assertThat(value.rawText()).isEqualTo("1\nx y");
    }

    /**
     * Returns one parsed plain value by root-entry index.
     *
     * @param file parsed file
     * @param index entry index
     * @return the concrete plain value
     */
    @NotNull
    private static PlainValueView value(@NotNull final FileView file, final int index) {
        return (PlainValueView) file.rootSection().entries().get(index).value();
    }
}
