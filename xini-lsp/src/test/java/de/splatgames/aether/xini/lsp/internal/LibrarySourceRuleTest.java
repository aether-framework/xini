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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the test for a library source file agrees with the lexer on where a comment ends.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibrarySourceRuleTest {

    /**
     * Header of a library source file.
     */
    private static final String HEADER = "#xini 1.1\n#module xini.zed\n#scripts allow\n[db]\n";

    @Test
    @DisplayName("a secret after a lone carriage return is not hidden in a comment")
    void loneCarriageReturnEndsTheComment() {
        final String text = HEADER + "//\rsecret p: string = ${ {\n/// hunter2\n"
                + "fn f(a: string = \"hunter2\") -> string { \"hunter2\" }\nf() } }";

        assertThat(LibraryDocument.isSource(text)).isFalse();
    }

    @Test
    @DisplayName("whatever ends a line for the lexer, a secret that the parser reads is never hidden")
    void lineEndsAgreeWithTheLexer() {
        for (final String end : List.of("\n", "\r", "\r\n", "\u2028", "\u2029", "\u0085", "\f", "\u000b", "\u001c",
                "\u001e")) {
            for (final String comment : List.of("//", "/// ", "// x ", "; ", "# ")) {
                final String text = HEADER + comment + end + "secret p = 1\n";
                final boolean parsed = !SecretSyntax.valueRanges(XiniLanguage.library().parse(
                        SourceUnit.standalone(SourceText.of("t", text)), Cancellation.NONE).tree().root(),
                        Cancellation.NONE).isEmpty();
                if (parsed) {
                    assertThat(LibraryDocument.isSource(text)).as(comment + " then " + (int) end.charAt(0))
                            .isFalse();
                }
            }
        }
    }

    @Test
    @DisplayName("a secret in a comment keeps a library file")
    void commentsAndStringsKeepTheFile() {
        assertThat(LibraryDocument.isSource(HEADER + "; secret\n# secret\nk = 1\n")).isTrue();
        assertThat(LibraryDocument.isSource(HEADER + "secret k = 1\n")).isFalse();
        assertThat(LibraryDocument.isSource("#xini 1.1\n#module acme.x\n")).isFalse();
    }
}
