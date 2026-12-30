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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests which text beside a body is left for the parser.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CaretRepairTest {

    /**
     * Completes the last computed value of a file.
     *
     * @param marked the file with one {@code ¦}
     * @return the completed text
     */
    @NotNull
    private static String repaired(@NotNull final String marked) {
        final int caret = marked.indexOf('¦');
        final String text = marked.substring(0, caret) + marked.substring(caret + 1);
        final SyntaxNode root = XiniLanguage.of(XiniLevel.XINI, XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED))
                .parse(SourceUnit.standalone(SourceText.of("a.xini", text))).tree().root();
        SyntaxNode body = null;
        for (final SyntaxNode node : root.descendants()) {
            body = XiniKind.of(node.kind()) == XiniKind.COMPUTED_VALUE ? node : body;
        }
        assertThat(body).isNotNull();
        return CaretRepair.of(text, body, caret, Cancellation.NONE).text();
    }

    @Test
    @DisplayName("items beside the body become blanks that take few lines")
    void blanksOtherItems() {
        assertThat(repaired("""
                #xini 1
                a = 1
                script {
                  const B: int = 2;
                }
                [one]
                b = 2
                c = 3
                [two]
                d = 4
                v = ${ x¦ }
                e = 5
                f = 6
                """)).isEqualTo("#xini 1\n     \n" + " ".repeat(42)
                + "\n     \n[two]\n     \nv = ${ x }\n     \n     \n");
    }

    @Test
    @DisplayName("a comment between items stays and ends the blank line")
    void keepsComments() {
        assertThat(repaired("[s]\r\na = 1\r\nb = 2\r\nc = 3\r\nd = 4\r\n; note\r\ne = 5\r\nv = ${ x¦ }\r\n"))
                .isEqualTo("[s]\r\n     \r\n" + " ".repeat(12)
                        + "\r\n     \r\n; note\r\n     \r\nv = ${ x }\r\n");
    }
}
