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

package de.splatgames.aether.xini.intellij.structure;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;


/**
 * Verifies the names, conditions, icons and offsets of declarations.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniOutlineNamesTest {

    /**
     * The platform with the parser of XINI.
     */
    private static PlatformProject platform;

    @BeforeAll
    static void start() {
        platform = new PlatformProject();
    }

    @AfterAll
    static void stop() {
        platform.close();
    }

    @Test
    @DisplayName("a name is what the file says, on one line")
    void names() {
        assertEquals("\"x y\".b", first("\"x y\".b = 1\n"));
        assertEquals("f(a: int, b: Map<str, int>)", first("fn f(a: int, /* c */\n    b: Map<str,\n int>) { a }\n"));
        assertEquals("f()", first("fn f( ) { 1 }\n"));
        assertEquals("pw", first("secret pw = hunter2\n"));
    }

    @Test
    @DisplayName("an INI file has its names without the blanks around them")
    void ini() {
        final PsiFile file = platform.file("a.ini", "[my section]\n  some key  = 1\n");
        assertEquals(List.of("my section", " some key"), Outlines.of(file));
    }

    @Test
    @DisplayName("an element that is no declaration has neither name, condition nor icon")
    void others() {
        final PsiFile file = platform.file("a.xini", "a = 1\n");
        final PsiElement leaf = file.findElementAt(4);

        assertNotNull(leaf);
        assertNull(XiniOutlineNames.of(leaf));
        assertNull(XiniOutlineNames.condition(leaf));
        assertNull(XiniOutlineNames.icon(leaf));
        assertNull(XiniOutlineNames.of(file));
    }

    @Test
    @DisplayName("a long condition is cut after 60 characters")
    void longCondition() {
        final PsiFile file = platform.file("a.xini", "#if " + "A".repeat(80) + "\na = 1\n#endif\n");
        final PsiElement key = XiniOutlineTree.children(file).getFirst();

        assertEquals("#if " + "A".repeat(56) + "...", XiniOutlineNames.condition(key));
    }

    @Test
    @DisplayName("the conditions around the innermost one stand before it, shortened")
    void outerConditions() {
        final PsiFile file = platform.file("a.xini",
                "#if " + "A".repeat(80) + "\n#if B\n#if C\nk = 1\n#endif\n#endif\n#endif\n");
        final PsiElement key = XiniOutlineTree.children(file).getFirst();

        assertEquals("#if " + "A".repeat(26) + "... \u203a #if C", XiniOutlineNames.condition(key));
    }

    @Test
    @DisplayName("the caret goes to the name, not to a modifier or an attribute before it")
    void offsets() {
        assertEquals(7, XiniOutlineNames.offset(XiniOutlineTree.children(
                platform.file("a.xini", "secret pw = 1\n")).getFirst()));
        assertEquals(1, XiniOutlineNames.offset(XiniOutlineTree.children(
                platform.file("a.xini", "[db]\n")).getFirst()));
    }

    @Test
    @DisplayName("every declaration has an icon")
    void icons() {
        final PsiFile file = platform.file("a.xini", """
                a = 1
                fn f() { 1 }
                check c = true
                unit Len: int { mm = 1 }
                script {
                  fn g() { 1 }
                  struct P { x: int }
                  enum E { A }
                  impl P { fn m() { 1 } }
                  const N: int = 3;
                  type T = int;
                  extern fn h(x: int) -> int;
                  extern clock;
                }
                [db]
                """);
        final List<PsiElement> open = new ArrayList<>(XiniOutlineTree.children(file));
        int count = 0;
        while (!open.isEmpty()) {
            final PsiElement element = open.removeLast();
            assertNotNull(XiniOutlineNames.icon(element), XiniOutlineNames.of(element));
            open.addAll(XiniOutlineTree.children(element));
            count++;
        }
        assertEquals(18, count);
    }

    /**
     * Returns the name of the first declaration.
     *
     * @param text text of a file
     * @return the name
     */
    @NotNull
    private static String first(@NotNull final String text) {
        return Outlines.of(platform.file("a.xini", text)).getFirst();
    }
}
