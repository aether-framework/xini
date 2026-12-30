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

import com.intellij.lang.Language;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * Verifies the breadcrumbs at a caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniBreadcrumbsTest {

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
    @DisplayName("a key shows its section, the branches around it and itself")
    void keys() {
        assertEquals(List.of("a"), crumbs("a = |1\n"));
        assertEquals(List.of("db", "url"), crumbs("[db]\nurl = [1, |2]\n"));
        assertEquals(List.of("db", "#if DEV", "#if X", "url"),
                crumbs("[db]\n#if DEV\n#if X\nu|rl = 1\n#endif\n#endif\n"));
        assertEquals(List.of("db", "#else", "url"), crumbs("[db]\n#if DEV\n#else\nurl| = 1\n#endif\n"));
    }

    @Test
    @DisplayName("a function in a script shows the section, the script and its parameters")
    void functions() {
        assertEquals(List.of("db", "script", "double(a: int)"),
                crumbs("[db]\nscript {\n  fn double(a: int) -> int {\n    let x = 1;\n    |x\n  }\n}\n"));
        assertEquals(List.of("script", "E", "C", "z"), crumbs("script {\n enum E { C { |z: int } }\n}\n"));
        assertEquals(List.of("Len", "mm"), crumbs("unit Len: int { mm = |1 }\n"));
    }

    @Test
    @DisplayName("a function inside a function shows both")
    void functionsInFunctions() {
        assertEquals(List.of("outer()", "inner(a: int)"),
                Outlines.crumbs(platform, "fn outer() {\n  fn inner(a: int) { |a }\n}\n"));
    }

    @Test
    @DisplayName("a comment and a blank line belong to the section above them")
    void gaps() {
        assertEquals(List.of("db"), crumbs("[db]\na = 1\n; no|te\nb = 2\n"));
        assertEquals(List.of("db"), crumbs("[db]\na = 1\n\n|\n[web]\n"));
        assertEquals(List.of("db"), crumbs("[db]\na = 1\n; one\n; t|wo\n\n[web]\n"));
        assertEquals(List.of(), crumbs("; no|te\n\n[db]\n"));
    }

    @Test
    @DisplayName("a file without a declaration at the caret has no breadcrumbs")
    void none() {
        assertEquals(List.of(), crumbs("|"));
        assertEquals(List.of(), crumbs("#xini |1.1\n"));
    }

    @Test
    @DisplayName("only XINI has these breadcrumbs")
    void languages() {
        assertArrayEquals(new Language[]{XiniPsiLanguage.INSTANCE}, new XiniBreadcrumbs().getLanguages());
    }

    /**
     * Lists the breadcrumbs at a mark.
     *
     * @param marked text with one {@code |}
     * @return the crumbs from the outermost to the innermost
     */
    @NotNull
    private static List<String> crumbs(@NotNull final String marked) {
        return Outlines.crumbs(platform, marked);
    }
}
