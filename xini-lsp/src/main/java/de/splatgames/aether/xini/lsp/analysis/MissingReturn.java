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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.internal.Indentation;
import org.jetbrains.annotations.NotNull;

/**
 * Lays out the {@code return} that the checker proposes for a body without its result: on a line of its own, indented
 * as the file is, in front of the closing brace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingReturn {

    /**
     * How the proposed text begins.
     */
    private static final String RETURN = "return ";

    /**
     * Not instantiable.
     */
    private MissingReturn() {
        throw new AssertionError("no instances");
    }

    /**
     * Lays out the change that inserts {@code return <value>; } before a closing brace.
     *
     * @param text the text of the document
     * @param proposed the change of the checker
     * @return the change as the file would write it, and the kind that selects its value
     */
    @NotNull
    static Laid layOut(@NotNull final String text, @NotNull final TextEdit proposed) {
        final int brace = proposed.span().start();
        final String statement = proposed.replacement().stripTrailing();
        final int lineStart = text.lastIndexOf('\n', brace - 1) + 1;
        final String before = text.substring(lineStart, brace);
        final String end = text.contains("\r\n") ? "\r\n" : "\n";
        final String outer = Indentation.blanks(before);
        final String indent = outer + Indentation.unit(text, outer);
        final int from;
        final int to;
        final String head;
        final String tail;
        if (before.isBlank()) {
            from = lineStart;
            to = lineStart;
            head = indent;
            tail = end;
        } else {
            from = lineStart + before.stripTrailing().length();
            to = brace;
            head = end + indent;
            tail = end + outer;
        }
        return new Laid(TextEdit.replace(Span.of(proposed.span().unit(), from, to), head + statement + tail),
                ValueSelection.kind(from + head.length() + RETURN.length(),
                        statement.length() - RETURN.length() - 1));
    }

    /**
     * A change as it is written.
     *
     * @param edit the edit
     * @param kind the kind that selects the made-up value
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Laid(@NotNull TextEdit edit, @NotNull CodeActionKind kind) {
    }
}
