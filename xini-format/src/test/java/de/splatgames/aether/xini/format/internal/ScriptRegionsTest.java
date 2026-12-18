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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies structured-script membership, break prefixes, symbol shapes and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRegionsTest {

    /**
     * Distinguishes opaque forms and condition expressions from structured script nodes of shared kinds.
     */
    @Test
    @DisplayName("membership is limited to structured script bodies and their owning forms")
    void classifiesScriptMembership() {
        final SyntaxNode opaqueRoot = parse("#if X>1\n#endif\nx = ${ a>1 }\n", ScriptStructure.OPAQUE);
        final ScriptRegions opaque = ScriptRegions.of(opaqueRoot, Cancellation.NONE);
        for (final SyntaxNode node : opaqueRoot.descendants()) {
            assertThat(opaque.isScriptNode(node)).isFalse();
        }

        final SyntaxNode root = parse("#if X>1\n#endif\nx = ${ a>1 }\n", ScriptStructure.STRUCTURED);
        final ScriptRegions regions = ScriptRegions.of(root, Cancellation.NONE);
        for (final SyntaxNode node : root.descendants()) {
            final boolean insideCondition = hasAncestor(node, XiniKind.CONDITION);
            if (insideCondition || XiniKind.of(node.kind()) == XiniKind.CONDITION) {
                assertThat(regions.isScriptNode(node)).isFalse();
            }
        }
        final SyntaxNode computed = node(root, XiniKind.COMPUTED_VALUE);
        final SyntaxNode body = node(root, XiniKind.SCRIPT_BODY);
        final SyntaxNode binary = nodeInside(body, XiniKind.BINARY_EXPR);
        assertThat(regions.isScriptNode(computed)).isTrue();
        assertThat(regions.isScriptNode(body)).isTrue();
        assertThat(regions.isScriptNode(binary)).isTrue();
    }

    /**
     * Counts only newline trivia between tokens, not physical line terminators inside one token.
     */
    @Test
    @DisplayName("break prefix ignores text-block and block-comment contents")
    void indexesOnlyTriviaBreaks() {
        assertThat(hasBreak("x = ${ { a } }\n", XiniKind.BLOCK_EXPR)).isFalse();
        assertThat(hasBreak("x = ${ {\n a } }\n", XiniKind.BLOCK_EXPR)).isTrue();
        assertThat(hasBreak("x = ${ f(\"\"\"\n x\n \"\"\") }\n", XiniKind.CALL_EXPR)).isFalse();
        assertThat(hasBreak("x = ${ f(/* a\n b */) }\n", XiniKind.CALL_EXPR)).isFalse();
    }

    /**
     * Keeps an enclosing interpolation visible after a nested interpolation ends.
     */
    @Test
    @DisplayName("nested interpolations contain nodes after their inner interpolation")
    void indexesNestedInterpolationContainment() {
        final SyntaxNode root = parse("x = ${ \"a\\{ \"\\{ y }\" + f(\n1) }b\" }\n", ScriptStructure.STRUCTURED);
        final ScriptRegions regions = ScriptRegions.of(root, Cancellation.NONE);

        assertThat(regions.isInsideInterpolation(node(root, XiniKind.CALL_EXPR))).isTrue();
    }

    /**
     * Selects only a whole dotted word chain that had a non-joint dot boundary.
     */
    @Test
    @DisplayName("symbol shape records spaced whole-body dotted words only")
    void indexesSpacedSymbolShapes() {
        assertThat(isSymbol("x = ${ os.null }\n")).isFalse();
        assertThat(isSymbol("x = ${ os . null }\n")).isTrue();
        assertThat(isSymbol("x = ${ a . b + 1 }\n")).isFalse();
        assertThat(isSymbol("x = ${ true . value }\n")).isFalse();
    }

    /**
     * Rejects null roots, cancellation tokens and query nodes with parameter names.
     */
    @Test
    @DisplayName("region index rejects null arguments")
    void rejectsNullArguments() {
        final SyntaxNode root = parse("x = ${ a + b }\n", ScriptStructure.STRUCTURED);
        final ScriptRegions regions = ScriptRegions.of(root, Cancellation.NONE);

        assertThatNullPointerException().isThrownBy(() -> ScriptRegions.of(null, Cancellation.NONE))
                .withMessage("root");
        assertThatNullPointerException().isThrownBy(() -> ScriptRegions.of(root, null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> regions.isScriptNode(null)).withMessage("node");
        assertThatNullPointerException().isThrownBy(() -> regions.hasBreakInside(null)).withMessage("node");
        assertThatNullPointerException().isThrownBy(() -> regions.isSymbolShaped(null)).withMessage("node");
    }

    /**
     * Stops construction immediately when the request was cancelled.
     */
    @Test
    @DisplayName("pre-cancelled region construction throws cancellation")
    void observesCancellation() {
        final SyntaxNode root = parse("x = ${ a + b }\n", ScriptStructure.STRUCTURED);
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThatThrownBy(() -> ScriptRegions.of(root, source.token())).isInstanceOf(CancelledException.class);
    }

    /**
     * Evaluates one node kind's indexed break fact.
     *
     * @param body script source after the common header
     * @param kind node kind to query
     * @return indexed break fact
     */
    private static boolean hasBreak(@NotNull final String body, @NotNull final XiniKind kind) {
        final SyntaxNode root = parse(body, ScriptStructure.STRUCTURED);
        return ScriptRegions.of(root, Cancellation.NONE).hasBreakInside(node(root, kind));
    }

    /**
     * Evaluates symbol classification for a computed value and its body.
     *
     * @param body script source after the common header
     * @return whether both owner and body are protected
     */
    private static boolean isSymbol(@NotNull final String body) {
        final SyntaxNode root = parse(body, ScriptStructure.STRUCTURED);
        final ScriptRegions regions = ScriptRegions.of(root, Cancellation.NONE);
        return regions.isSymbolShaped(node(root, XiniKind.COMPUTED_VALUE))
                && regions.isSymbolShaped(node(root, XiniKind.SCRIPT_BODY));
    }

    /**
     * Parses one file with the requested script structure.
     *
     * @param body source below the common allow header
     * @param structure script parsing policy
     * @return parsed syntax root
     */
    @NotNull
    private static SyntaxNode parse(@NotNull final String body, @NotNull final ScriptStructure structure) {
        final String text = "#xini 1\n#scripts allow\n" + body;
        return XiniLanguage.xini(XiniParseOptions.defaults().withScriptStructure(structure))
                .parse(SourceUnit.standalone(SourceText.of("regions.xini", text))).tree().root();
    }

    /**
     * Finds the first descendant of a requested kind.
     *
     * @param root search root
     * @param kind requested kind
     * @return matching node
     * @throws AssertionError when absent
     */
    @NotNull
    private static SyntaxNode node(@NotNull final SyntaxNode root, @NotNull final XiniKind kind) {
        return nodeInside(root, kind);
    }

    /**
     * Finds the first descendant at or below one search root.
     *
     * @param root search root
     * @param kind requested kind
     * @return matching node
     * @throws AssertionError when absent
     */
    @NotNull
    private static SyntaxNode nodeInside(@NotNull final SyntaxNode root, @NotNull final XiniKind kind) {
        if (XiniKind.of(root.kind()) == kind) {
            return root;
        }
        for (final SyntaxNode candidate : root.descendants()) {
            if (XiniKind.of(candidate.kind()) == kind) {
                return candidate;
            }
        }
        throw new AssertionError("missing " + kind);
    }

    /**
     * Reports whether a node has one ancestor of a requested kind.
     *
     * @param node node whose parents are inspected
     * @param kind requested ancestor kind
     * @return {@code true} when a parent matches
     */
    private static boolean hasAncestor(@NotNull final SyntaxNode node, @NotNull final XiniKind kind) {
        SyntaxNode parent = node.parent();
        while (parent != null) {
            if (XiniKind.of(parent.kind()) == kind) {
                return true;
            }
            parent = parent.parent();
        }
        return false;
    }
}
