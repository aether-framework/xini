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

package de.splatgames.aether.xini.syntax.view.script.body;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.ScriptViewTest;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies discovery and tail access for structured script bodies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructuredBodyViewTest {

    /**
     * Finds structured bodies while rejecting opaque and empty public bodies.
     */
    @Test
    @DisplayName("structured body discovery distinguishes expression nodes from opaque tokens")
    void findsStructuredBodyOnly() {
        final ScriptBodyView structured = new ScriptBodyView(
                ScriptViewTest.node("let x = 1; x += 1; self.base + x", XiniKind.SCRIPT_BODY));
        final ScriptBodyView opaque = publicBody("x = ${ self.base + 1 }\n");
        final ScriptBodyView empty = publicBody("x = ${}\n");

        final StructuredBodyView view = StructuredBodyView.find(structured);
        assertThat(view).isNotNull();
        assertThat(view.tail()).isInstanceOf(BinaryExprView.class);
        assertThat(view.statements()).extracting(Object::getClass)
                .containsExactly(LetStmtView.class, AssignStmtView.class);
        assertThat(view.statements()).isUnmodifiable();
        assertThat(StructuredBodyView.find(opaque)).isNull();
        assertThat(StructuredBodyView.find(empty)).isNull();
        assertThatNullPointerException().isThrownBy(() -> StructuredBodyView.find(null));
    }

    /**
     * Parses one body through the public opaque parser.
     *
     * @param text complete source text
     * @return script body view
     * @throws AssertionError if the tree contains no script body
     */
    @NotNull
    private static ScriptBodyView publicBody(@NotNull final String text) {
        final SyntaxNode root = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("body.xini", text))).tree().root();
        for (final SyntaxNode node : root.descendants()) {
            if (node.kind().equals(XiniKind.SCRIPT_BODY.kind())) {
                return new ScriptBodyView(node);
            }
        }
        throw new AssertionError("public parse tree has no SCRIPT_BODY");
    }
}
