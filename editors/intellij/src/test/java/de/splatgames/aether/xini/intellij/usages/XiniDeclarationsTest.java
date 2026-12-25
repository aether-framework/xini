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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.model.psi.PsiSymbolDeclaration;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests which names of a file count as declared where they stand.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("A declared name")
class XiniDeclarationsTest {

    /**
     * Start of a script.
     */
    private static final String SCRIPT = "#xini 1.1\n#scripts allow\nscript {\n";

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

    @ParameterizedTest
    @ValueSource(strings = {"«port» = 1\n«next» = ${ self.port }\n",
            "read-only «a.b» = 1\n", "[«server.http»]\n«host» = 'a'\n",
            "#define «FAST»\n#define «if» // why\n#undef FAST\n#if FAST\n«a» = 1\n#endif\n",
            "unit «Weight»: long { «g» = 1, «kg» = 1000g }\n",
            "fn «f»(«a»: int) -> int { a }\n"})
    @DisplayName("stands in the data of a file")
    void data(final String marked) {
        assertDeclared("#xini 1.1\n" + marked);
    }

    @ParameterizedTest
    @ValueSource(strings = {"const «LIMIT»: int = 5;", "type «Name» = string;", "enum «Mode» { «Fast», «Slow» }",
            "struct «Point» { «x»: int }", "impl Mode { fn «speed»(self) -> int { 1 } }",
            "pub fn «pick»(«a»: int) -> int { let «b» = a; b }",
            "fn «f»(«p»: Point) -> int { for «i» in 0..3 { g(i); } match p { Point { «x» } => x, «other» => 1 } }",
            "fn «f»(«p»: Point) -> int { match p { Point { x: «y» } => y, Mode::Fast => 1, _ => 2 } }",
            "fn «f»() -> int { let «g» = |«n»| n + 1; g(1) }", "use steps::stride;",
            "fn «f»(«total»: int) -> int {"})
    @DisplayName("stands in a script")
    void scripts(final String marked) {
        assertDeclared(SCRIPT + "    " + marked + "\n}\n");
    }

    /**
     * Compares the declared names of a text with its marks.
     *
     * @param marked text with each declared name in «»
     */
    private static void assertDeclared(@NotNull final String marked) {
        final String text = marked.replaceAll("[«»]", "");
        final StringBuilder found = new StringBuilder(text);
        for (final PsiSymbolDeclaration declaration : declared(platform.file("a.xini", text)).reversed()) {
            found.insert(declaration.getAbsoluteRange().getEndOffset(), "»")
                    .insert(declaration.getAbsoluteRange().getStartOffset(), "«");
        }
        assertEquals(marked, found.toString());
    }

    /**
     * Collects the declared names of a file.
     *
     * @param file the file
     * @return the declarations in the order of the text
     */
    @NotNull
    private static List<PsiSymbolDeclaration> declared(@NotNull final PsiFile file) {
        final XiniDeclarations provider = new XiniDeclarations();
        final List<PsiSymbolDeclaration> found = new ArrayList<>();
        for (final PsiElement element : PsiTreeUtil.collectElements(file, element -> true)) {
            found.addAll(provider.getDeclarations(element, -1));
        }
        return found;
    }
}
