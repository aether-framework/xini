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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the public grammar factory and profile dispatch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniGrammarTest {

    @Test
    @DisplayName("INI grammar factory rejects a null profile")
    void rejectsNullProfile() {
        assertThatNullPointerException().isThrownBy(() -> XiniGrammar.ini(null)).withMessage("profile");
    }

    @Test
    @DisplayName("XINI grammar factory is shared")
    void xiniFactoryIsShared() {
        assertThat(XiniGrammar.xini()).isSameAs(XiniGrammar.xini());
    }

    @Test
    @DisplayName("explicit conditional limits reject every value outside the bounded range")
    void validatesConditionalLimits() {
        assertThatThrownBy(() -> XiniGrammar.xini(0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxConditionalNesting must be in [1, 512]: 0");
        assertThatThrownBy(() -> XiniGrammar.xini(513, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxConditionalNesting must be in [1, 512]: 513");
        assertThatThrownBy(() -> XiniGrammar.xini(1, 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxConditionNesting must be in [1, 512]: 0");
        assertThatThrownBy(() -> XiniGrammar.xini(1, 513)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxConditionNesting must be in [1, 512]: 513");
        assertThat(XiniGrammar.xini(1, 512)).isNotNull();
        assertThatThrownBy(() -> XiniGrammar.xiniStructured(0, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniGrammar.xiniStructured(1, 513))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniGrammar.xiniWhenHeaderAllows(513, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniGrammar.xiniWhenHeaderAllows(1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(XiniGrammar.xiniStructured(1, 512)).isNotNull();
        assertThat(XiniGrammar.xiniWhenHeaderAllows(1, 512)).isNotNull();
    }

    @Test
    @DisplayName("XINI grammar remains total for token streams begun in foreign lexer frames")
    void foreignInitialFramesRemainTotal() {
        final List<XiniMode> modes = List.of(
                new XiniMode.Value(),
                new XiniMode.SectionHeader(false),
                new XiniMode.Composite(1),
                new XiniMode.Type(XiniMode.Type.Form.ANNOTATION),
                new XiniMode.Trailer(true));
        final List<String> texts = List.of("value", "name]", "1]", "int = 1", "tail");
        final Language base = XiniLanguage.xini().language();

        for (int index = 0; index < modes.size(); index++) {
            final String text = texts.get(index);
            final SourceUnit unit = SourceUnit.standalone(SourceText.of("test.xini", text));
            final Language language = base.toBuilder().lexOptions(
                    base.lexOptions().withInitialModes(ModeStack.of(modes.get(index)))).build();
            final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);
            final ParseResult<Void> direct = Parsing.parseTree(
                    tokens, XiniKind.FILE.kind(),
                    XiniGrammar.xini(), XiniGrammar::file);
            final Diagnostics diagnostics = language.newDiagnostics();
            final SyntaxTree tree = language.parse(tokens, diagnostics, Cancellation.NONE);

            assertThat(direct.aborted()).isFalse();
            assertThat(tree.text()).isEqualTo(text);
        }
    }

    @Test
    @DisplayName("every profile grammar parses malformed lines losslessly")
    void profilesRemainTotal() {
        for (final XiniProfile profile : XiniProfile.values()) {
            final String text = "flag\n[s] x\n= value\n";
            final XiniParseOptions options = XiniParseOptions.defaults().withProfile(profile);

            assertThat(XiniLanguage.ini(options).parse(SourceUnit.standalone(
                    SourceText.of("test.ini", text))).tree().text()).isEqualTo(text);
        }
    }
}
