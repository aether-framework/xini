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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Provides the exact-kind syntactic highlighting table for XINI and INI files.
 *
 * <p>The classifier maps only categories whose meaning is fixed by syntax. A {@code BARE_VALUE} is configuration text
 * and therefore has the {@link HighlightKind#STRING} category even when its spelling looks numeric or boolean; number
 * literals inside script syntax have {@link HighlightKind#NUMBER}. Identifier roles that need name or type analysis
 * remain unclassified. The shared classifier is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniHighlighting {

    /**
     * Complete set of punctuation kinds presented as operators.
     */
    @NotNull
    private static final KindSet OPERATORS = XiniKind.KINDS.setOf(
            XiniKind.EQUALS, XiniKind.COLON, XiniKind.LT, XiniKind.GT, XiniKind.QUESTION,
            XiniKind.ARROW, XiniKind.COLON_COLON, XiniKind.DOT_DOT, XiniKind.DOT_DOT_EQ,
            XiniKind.FAT_ARROW, XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT_EQ,
            XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT,
            XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.STAR_PERCENT,
            XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE, XiniKind.STAR_PIPE,
            XiniKind.AMP, XiniKind.PIPE, XiniKind.CARET, XiniKind.BANG, XiniKind.SHL,
            XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.QUESTION_QUESTION,
            XiniKind.PLUS_EQ, XiniKind.MINUS_EQ, XiniKind.STAR_EQ, XiniKind.SLASH_EQ,
            XiniKind.PERCENT_EQ, XiniKind.AMP_EQ, XiniKind.PIPE_EQ, XiniKind.CARET_EQ,
            XiniKind.SHL_EQ, XiniKind.GT_EQ, XiniKind.SHR, XiniKind.SHR_EQ);

    /**
     * Shared immutable syntax classifier.
     */
    @NotNull
    public static final TokenClassifier CLASSIFIER = create();

    /**
     * Prevents construction of the classifier namespace.
     *
     * @throws AssertionError always
     */
    private XiniHighlighting() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the complete non-overlapping classifier table.
     *
     * @return immutable classifier
     */
    @NotNull
    private static TokenClassifier create() {
        return TokenClassifier.builder()
                .map(XiniKindSets.COMMENTS, HighlightKind.COMMENT)
                .map(XiniKindSets.DIRECTIVE_KEYWORDS, HighlightKind.MACRO)
                .map(XiniKindSets.MODIFIERS, HighlightKind.MODIFIER)
                .map(XiniKind.KW_UNIT.kind(), HighlightKind.KEYWORD)
                .map(XiniKind.KW_PUB.kind(), HighlightKind.KEYWORD)
                .map(XiniKind.KW_FN.kind(), HighlightKind.KEYWORD)
                .map(XiniKind.KW_CHECK.kind(), HighlightKind.KEYWORD)
                .map(XiniKind.KW_SCRIPT.kind(), HighlightKind.KEYWORD)
                .map(XiniKind.KW_MUT.kind(), HighlightKind.KEYWORD)
                .map(XiniKindSets.SCRIPT_KEYWORDS, HighlightKind.KEYWORD)
                .map(XiniKindSets.STRINGS, HighlightKind.STRING)
                .map(XiniKind.TEMPLATE_START.kind(), HighlightKind.STRING)
                .map(XiniKind.TEMPLATE_TEXT.kind(), HighlightKind.STRING)
                .map(XiniKind.TEMPLATE_END.kind(), HighlightKind.STRING)
                .map(XiniKind.BARE_VALUE.kind(), HighlightKind.STRING)
                .map(XiniKindSets.NUMBER_LITERALS, HighlightKind.NUMBER)
                .map(XiniKind.SECTION_TEXT.kind(), HighlightKind.NAMESPACE)
                .map(XiniKind.KEY_TEXT.kind(), HighlightKind.PROPERTY)
                .map(XiniKind.AT.kind(), HighlightKind.DECORATOR)
                .map(OPERATORS, HighlightKind.OPERATOR)
                .build();
    }
}
