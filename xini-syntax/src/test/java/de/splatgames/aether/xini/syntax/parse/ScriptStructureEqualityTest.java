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

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that optional expression structure never changes the lossless token stream.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptStructureEqualityTest {

    /**
     * Compares opaque and structured parsing for representative valid and malformed bodies.
     *
     * @param body computed-value body source
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "self.base + 1",
            "Point { x: 1, ..base }",
            "match x { Some(v) if ok => v, _ => 0 }",
            "|x: Value| -> Result { return x? }",
            "a +; b",
            "((((a",
            "\"prefix \\{name}\"",
            "a >= b",
            "a >> b",
            "a >>= b; a"
    })
    @DisplayName("structured and opaque computed values retain identical token kinds and ranges")
    void retainsOpaqueTokenSequence(@NotNull final String body) {
        final String text = "x = ${ " + body + " }\nk = 1\n";
        final XiniParse opaque = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("opaque.xini", text)));
        final ScriptParseSupport.Parsed structured = ScriptParseSupport.parse(text);

        assertThat(structured.tree().text()).isEqualTo(opaque.tree().text()).isEqualTo(text);
        assertThat(tokens(structured.tree().root())).containsExactlyElementsOf(tokens(opaque.tree().root()));
        assertThat(scriptBody(opaque.tree().root()).children()).isEmpty();
        assertThat(scriptBody(structured.tree().root()).children()).isNotEmpty();
    }

    /**
     * Materializes token kinds and ranges in document order.
     *
     * @param root tree root
     * @return token signatures
     */
    @NotNull
    private static List<String> tokens(@NotNull final SyntaxNode root) {
        final List<String> result = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            final int start = token.range().start();
            final int end = token.range().end();
            if (token.kind().equals(XiniKind.GT_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.EQUALS, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, start + 2));
                result.add(signature(XiniKind.EQUALS, start + 2, end));
            } else {
                result.add(token.kind().name() + '@' + start + ".." + end);
            }
        }
        return result;
    }

    /**
     * Formats one expanded source-token signature.
     *
     * @param kind source token declaration
     * @param start inclusive source offset
     * @param end exclusive source offset
     * @return stable kind and range signature
     */
    @NotNull
    private static String signature(@NotNull final XiniKind kind, final int start, final int end) {
        return kind.name() + '@' + start + ".." + end;
    }

    /**
     * Finds the sole script-body descendant in a test tree.
     *
     * @param root tree root
     * @return script-body node
     * @throws AssertionError if no body exists
     */
    @NotNull
    private static SyntaxNode scriptBody(@NotNull final SyntaxNode root) {
        for (final SyntaxNode node : root.descendants()) {
            if (node.kind().equals(XiniKind.SCRIPT_BODY.kind())) {
                return node;
            }
        }
        throw new AssertionError("test tree has no SCRIPT_BODY");
    }
}
