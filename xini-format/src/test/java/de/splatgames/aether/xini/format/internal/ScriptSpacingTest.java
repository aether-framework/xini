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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the complete structured-script spacing table and its lexical glue guard.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptSpacingTest {

    /**
     * Exercises every ordered spacing row with boundaries from parsed syntax.
     */
    @Test
    @DisplayName("spacing table covers punctuation groups prefixes closures ranges and defaults")
    void appliesOrderedSpacingTable() {
        assertThat(gap("f(1, 2)", XiniKind.ARG_LIST, "1", ",")).isEmpty();
        assertThat(gap("f( 1)", XiniKind.ARG_LIST, "(", "1")).isEmpty();
        assertThat(gap("\"a\\{ x }b\"", XiniKind.TEMPLATE_EXPR, "a", "\\{")).isEmpty();
        assertThat(gap("f (1)", XiniKind.CALL_EXPR, "f", "(")).isEmpty();
        assertThat(gapInScriptBlock("enum E { B (int) }", XiniKind.VARIANT, "B", "(")).isEmpty();
        assertThat(gap("a [0]", XiniKind.INDEX_EXPR, "a", "[")).isEmpty();
        assertThat(gapInFunction("fn f(x: List< int >) = x", XiniKind.TYPE_ARGUMENTS, "<", "int")).isEmpty();
        assertThat(gapInFunction("fn f(x: Map<string,int>) = x", XiniKind.TYPE_ARGUMENTS, ",", "int"))
                .isEqualTo(" ");
        assertThat(gap("! x", XiniKind.PREFIX_EXPR, "!", "x")).isEmpty();
        assertThat(gap("| x | x", XiniKind.CLOSURE_EXPR, "|", "x")).isEmpty();
        assertThat(gap("for i in 0..10 {}", XiniKind.RANGE_EXPR, "0", "..")).isEmpty();
        assertThat(gap("a+b", XiniKind.BINARY_EXPR, "a", "+")).isEqualTo(" ");
    }

    /**
     * Keeps an authored gap exactly when a normally joint boundary could re-lex.
     */
    @Test
    @DisplayName("glue guard distinguishes joint source from unsafe authored blanks")
    void preservesOnlyUnsafeAuthoredGaps() {
        assertThat(gap("for i in 0 .. 10 {}", XiniKind.RANGE_EXPR, "0", "..")).isEqualTo(" ");
        assertThat(gap("for i in 0..10 {}", XiniKind.RANGE_EXPR, "0", "..")).isEmpty();
        assertThat(gap("- -1", XiniKind.PREFIX_EXPR, "-", "-")).isEqualTo(" ");
        assertThat(gap("! x", XiniKind.PREFIX_EXPR, "!", "x")).isEmpty();
        assertThat(gapInFunction("fn f(x: List<List<int> >) = x", XiniKind.TYPE_ARGUMENTS, ">", ">"))
                .isEqualTo(" ");
        assertThat(gapInFunction("fn f(x: List<List<int>>) = x", XiniKind.TYPE_ARGUMENTS, ">", ">"))
                .isEmpty();
    }

    /**
     * Rejects null glue spellings with their parameter names.
     */
    @Test
    @DisplayName("glue predicate rejects null arguments")
    void rejectsNullArguments() {
        assertThatNullPointerException().isThrownBy(() -> ScriptSpacing.glueRisk(null, "x"))
                .withMessage("leftText");
        assertThatNullPointerException().isThrownBy(() -> ScriptSpacing.glueRisk("x", null))
                .withMessage("rightText");
    }

    /**
     * Checks all boundary-code-point classes used by the lexical glue predicate.
     *
     * @param left left token spelling
     * @param right right token spelling
     * @param expected expected glue risk
     */
    @ParameterizedTest(name = "{0} + {1} -> {2}")
    @CsvSource(delimiter = ';', textBlock = """
            a;b;true
            1;x;true
            >;>;true
            -;|;true
            *;|;true
            0;.;true
            .;1;true
            a;(;false
            );.;false
            ',';x;false
            "";x;false
            """)
    @DisplayName("glue risk classifies identifier operator and decimal boundaries")
    void classifiesGlueRisk(@NotNull final String left, @NotNull final String right, final boolean expected) {
        assertThat(ScriptSpacing.glueRisk(left, right)).isEqualTo(expected);
    }

    /**
     * Finds one boundary in a computed expression.
     *
     * @param expression script expression
     * @param parentKind requested direct parent kind
     * @param leftText last token text of the left element
     * @param rightText first token text of the right element
     * @return selected gap
     */
    @NotNull
    private static String gap(@NotNull final String expression, @NotNull final XiniKind parentKind,
                              @NotNull final String leftText, @NotNull final String rightText) {
        return gapIn("x = ${ " + expression + " }\n", parentKind, leftText, rightText);
    }

    /**
     * Finds one boundary in a section-level function.
     *
     * @param function complete function line
     * @param parentKind requested direct parent kind
     * @param leftText last token text of the left element
     * @param rightText first token text of the right element
     * @return selected gap
     */
    @NotNull
    private static String gapInFunction(@NotNull final String function, @NotNull final XiniKind parentKind,
                                        @NotNull final String leftText, @NotNull final String rightText) {
        return gapIn(function + "\n", parentKind, leftText, rightText);
    }

    /**
     * Finds one boundary in a script item block.
     *
     * @param item declaration inside the block
     * @param parentKind requested direct parent kind
     * @param leftText last token text of the left element
     * @param rightText first token text of the right element
     * @return selected gap
     */
    @NotNull
    private static String gapInScriptBlock(@NotNull final String item, @NotNull final XiniKind parentKind,
                                           @NotNull final String leftText, @NotNull final String rightText) {
        return gapIn("script { " + item + " }\n", parentKind, leftText, rightText);
    }

    /**
     * Parses structured syntax and evaluates one matching adjacent-element boundary.
     *
     * @param body script form below the allow header
     * @param parentKind requested direct parent kind
     * @param leftText last token text of the left element
     * @param rightText first token text of the right element
     * @return selected gap
     * @throws AssertionError when the requested boundary is absent
     */
    @NotNull
    private static String gapIn(@NotNull final String body, @NotNull final XiniKind parentKind,
                                @NotNull final String leftText, @NotNull final String rightText) {
        final SyntaxNode root = parse(body);
        for (final SyntaxNode node : root.descendants()) {
            if (XiniKind.of(node.kind()) != parentKind) {
                continue;
            }
            for (int index = 1; index < node.elementCount(); index++) {
                final SyntaxElement left = node.element(index - 1);
                final SyntaxElement right = node.element(index);
                final SyntaxToken leftToken = lastToken(left);
                final SyntaxToken rightToken = firstToken(right);
                if (leftToken != null && rightToken != null
                        && leftToken.text().equals(leftText) && rightToken.text().equals(rightText)) {
                    return ScriptSpacing.gap(parentKind, left, right, index - 1);
                }
            }
        }
        throw new AssertionError("missing " + parentKind + " boundary " + leftText + " / " + rightText);
    }

    /**
     * Parses one structured-script file.
     *
     * @param body script forms after the common header
     * @return syntax root
     */
    @NotNull
    private static SyntaxNode parse(@NotNull final String body) {
        final String text = "#xini 1\n#scripts allow\n" + body;
        return XiniLanguage.xini(XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED))
                .parse(SourceUnit.standalone(SourceText.of("spacing.xini", text))).tree().root();
    }

    /**
     * Returns an element's first represented token.
     *
     * @param element token or node
     * @return first token, or {@code null}
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).firstToken();
    }

    /**
     * Returns an element's last represented token.
     *
     * @param element token or node
     * @return last token, or {@code null}
     */
    @Nullable
    private static SyntaxToken lastToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).lastToken();
    }
}
