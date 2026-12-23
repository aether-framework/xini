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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.openapi.progress.ProcessCanceledException;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests which language a text is parsed with, and that the platform can stop the parser.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The parser of a file")
class XiniTreeSourceTest {

    /**
     * Collects the kinds of all nodes and tokens of a text.
     *
     * @param text text to parse
     * @param name name of its file
     * @param library whether it is a library text
     * @return the names of the kinds
     */
    @NotNull
    private static Set<String> kinds(@NotNull final String text, @NotNull final String name, final boolean library) {
        final SyntaxNode root = XiniTreeSource.parse(text, name, library, () -> {
        });
        final Set<String> kinds = new HashSet<>();
        for (final SyntaxNode node : root.descendants()) {
            kinds.add(node.kind().name());
        }
        final XiniTreeTokens tokens = XiniTreeTokens.of(root);
        for (int index = 0; index < tokens.size(); index++) {
            kinds.add(tokens.type(index).toString());
        }
        return kinds;
    }

    @Test
    @DisplayName("reads .xini as XINI and .ini as INI until its first line says otherwise")
    void choosesTheLevel() {
        final String text = "list = [1, 2]\n";
        final Set<String> xini = kinds(text, "x.xini", false);
        final Set<String> ini = kinds(text, "x.ini", false);
        assertTrue(xini.contains("LIST_VALUE"), xini::toString);
        assertFalse(ini.contains("LIST_VALUE"), ini::toString);
        assertTrue(kinds("#xini 1\n" + text, "x.ini", false).contains("LIST_VALUE"));
        assertFalse(kinds(text, "settings", false).contains("LIST_VALUE"));
    }

    @Test
    @DisplayName("knows documentation comments from version 1.1 on")
    void choosesTheVersion() {
        final String text = "\n/// The port.\nport = 1\n";
        assertTrue(kinds("#xini 1.1" + text, "x.xini", false).contains("DOC_LINE"));
        assertFalse(kinds("#xini 1" + text, "x.xini", false).contains("DOC_LINE"));
        assertFalse(kinds(text, "x.xini", false).contains("DOC_LINE"));
    }

    @Test
    @DisplayName("gives scripts their nodes")
    void parsesScripts() {
        final Set<String> kinds = kinds("v = ${ return 1 }\n", "x.xini", false);
        assertTrue(kinds.contains("RETURN_EXPR"), kinds::toString);
    }

    @Test
    @DisplayName("stops with the exception of the platform and works again afterwards")
    void stops() {
        final String text = "key = [1, 2, 3]\n".repeat(20_000);
        final AtomicInteger polls = new AtomicInteger();
        XiniTreeSource.parse(text, "x.xini", false, polls::incrementAndGet);
        assertTrue(polls.get() > 3, () -> "asked only " + polls.get() + " times");
        for (int allowed = 0; allowed < polls.get(); allowed += Math.max(1, polls.get() / 20)) {
            final ProcessCanceledException reason = new ProcessCanceledException();
            final AtomicInteger left = new AtomicInteger(allowed);
            assertSame(reason, assertThrows(ProcessCanceledException.class, () ->
                    XiniTreeSource.parse(text, "x.xini", false, () -> {
                        if (left.getAndDecrement() <= 0) {
                            throw reason;
                        }
                    })));
        }
        assertEquals(text, XiniTreeSource.parse(text, "x.xini", false, () -> {
        }).fullText());
    }
}
