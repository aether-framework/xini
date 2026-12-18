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

package de.splatgames.aether.xini.syntax.internal;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.parse.ScriptParseSupport;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies source-text-free direct-node operations shared by view packages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodeAccessTest {

    /**
     * Verifies validation and description failures do not disclose source text.
     */
    @Test
    @DisplayName("node validation names kinds and ranges without source text")
    void validatesWithoutText() {
        final SyntaxNode literal = node("private_value + 1", XiniKind.LITERAL_EXPR);

        assertThat(NodeAccess.requireKind(literal, XiniKind.KINDS.setOf(XiniKind.LITERAL_EXPR), "literal"))
                .isSameAs(literal);
        assertThat(NodeAccess.describe("Literal", literal)).startsWith("Literal[LITERAL_EXPR@")
                .doesNotContain("private_value");
        assertThatIllegalArgumentException().isThrownBy(() -> NodeAccess.requireKind(
                        literal, XiniKind.KINDS.setOf(XiniKind.ENTRY), "entry"))
                .withMessageContaining("LITERAL_EXPR").withMessageNotContaining("private_value");
        assertThatNullPointerException().isThrownBy(() -> NodeAccess.describe("Literal", null));
    }

    /**
     * Verifies token and typed-child access is shallow, ordered and bounded.
     */
    @Test
    @DisplayName("direct token and child operations preserve order and recovery")
    void readsDirectElements() {
        final SyntaxNode binary = node("1 + 2", XiniKind.BINARY_EXPR);

        assertThat(NodeAccess.firstToken(binary, XiniKind.KINDS.setOf(XiniKind.PLUS)))
                .isNotNull().extracting(token -> token.text()).isEqualTo("+");
        assertThat(NodeAccess.tokens(binary, XiniKind.KINDS.setOf(XiniKind.PLUS))).hasSize(1);
        assertThat(NodeAccess.children(binary, ExprView.TYPE)).hasSize(2);
        assertThat(NodeAccess.child(binary, LiteralExprView.TYPE, 0)).isNotNull();
        assertThat(NodeAccess.child(binary, LiteralExprView.TYPE, 2)).isNull();
        assertThat(NodeAccess.lastToken(binary)).isNotNull().extracting(token -> token.text()).isEqualTo("+");
        assertThatIllegalArgumentException().isThrownBy(() -> NodeAccess.child(binary, ExprView.TYPE, -1))
                .withMessage("ordinal must be non-negative: -1");
    }

    /**
     * Finds one structured descendant of a declaration kind.
     *
     * @param body computed-value body source
     * @param kind requested kind
     * @return first matching node
     * @throws AssertionError if no node has the requested kind
     */
    @NotNull
    private static SyntaxNode node(@NotNull final String body, @NotNull final XiniKind kind) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (node.kind().equals(kind.kind())) {
                return node;
            }
        }
        throw new AssertionError("test tree has no " + kind.name());
    }
}
