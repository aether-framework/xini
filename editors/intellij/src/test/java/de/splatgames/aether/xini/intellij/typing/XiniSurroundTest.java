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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.lang.LanguageSurrounders;
import com.intellij.lang.surroundWith.SurroundDescriptor;
import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.PsiElement;
import de.splatgames.aether.xini.intellij.XiniSurroundDescriptor;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Tests what Code | Surround With asks the language server about.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Surround With")
class XiniSurroundTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("asks about whole words of the selection without the blanks around them")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = ${ <a(); b();> 1 }`#    `a(); b();`
            `k = ${< a(); b(); >1 }`#    `a(); b();`
            `k = ${ <a> }`#              `a`
            `k = ${ < > a }`#            ``
            `k = ${ a<b(); c>() }`#      ``
            `k = ${ <ab(); c>d() }`#     ``
            """)
    void takesWholeWords(final String marked, final String expected) {
        this.open("a.xini", marked.replace("<", "").replace(">", ""));
        final int start = marked.indexOf('<');
        final PsiElement[] ends = this.elements(start, marked.indexOf('>') - 1);
        assertEquals(expected, ends.length == 0 ? "" : marked.replace("<", "").replace(">", "")
                .substring(ends[0].getTextRange().getStartOffset(), ends[1].getTextRange().getEndOffset()));
    }

    @Test
    @DisplayName("offers nothing without the language server")
    void needsTheServer() {
        this.open("a.xini", "k = ${ a(); 1 }");
        final PsiElement[] ends = this.elements(7, 11);
        assertEquals(2, ends.length);
        assertFalse(ReadAction.computeBlocking(
                () -> new XiniSurroundDescriptor().getSurrounders()[0].isApplicable(ends)));
        assertFalse(LanguageSurrounders.INSTANCE.allForLanguage(XiniPsiLanguage.INSTANCE).stream()
                .noneMatch(XiniSurroundDescriptor.class::isInstance));
    }

    /**
     * Returns what the platform gets for a selection of the open file.
     *
     * @param start start of the selection
     * @param end end of the selection
     * @return the elements
     */
    @NotNull
    private PsiElement @NotNull [] elements(final int start, final int end) {
        final AtomicReference<PsiElement[]> found = new AtomicReference<>();
        final SurroundDescriptor descriptor = new XiniSurroundDescriptor();
        this.run(() -> found.set(descriptor.getElementsToSurround(this.ide().getFile(), start, end)));
        return found.get();
    }
}
