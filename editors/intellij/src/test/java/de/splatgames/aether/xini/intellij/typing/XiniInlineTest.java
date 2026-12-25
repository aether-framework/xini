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

import com.intellij.codeInsight.hint.EditorHintListener;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInsight.intention.IntentionManager;
import com.intellij.lang.LanguageRefactoringSupport;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.HintHint;
import com.intellij.ui.LightweightHint;
import com.intellij.util.messages.MessageBusConnection;
import de.splatgames.aether.xini.intellij.XiniInlineHandler;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests where Refactor | Inline works, and that it uses the change of the list of Alt+Enter.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Inline variable")
class XiniInlineTest extends EditorTest {

    /**
     * A script with one variable.
     */
    private static final String SCRIPT = "k = ${ let n = 2; n }";

    /**
     * How many messages the editor has shown.
     */
    private final AtomicInteger messages = new AtomicInteger();

    @ParameterizedTest
    @DisplayName("works at the name behind let only")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = ${ let |n = 2; n }`#        true
            `k = ${ let mut |n = 2; n }`#    true
            `k = ${ let  |_n = 2; 1 }`#      true
            `k = ${ |let n = 2; n }`#        false
            `k = ${ let |mut n = 2; n }`#    false
            `k = ${ let n = |2; n }`#        false
            `k = ${ let n = 2; |n }`#        false
            `k = ${ let |(n, m) = p(); n }`# false
            `|k = 1`#                        false
            """)
    void worksAtTheName(final String marked, final boolean expected) {
        final int place = marked.indexOf('|');
        this.open("a.xini", marked.replace("|", ""));
        assertEquals(expected, this.canInline(place));
    }

    @Test
    @DisplayName("belongs to XINI")
    void belongsToTheLanguage() {
        assertTrue(new XiniInlineHandler().isEnabledForLanguage(XiniPsiLanguage.INSTANCE));
    }

    @Test
    @DisplayName("is run by the platform, which asks the language for its refactorings first")
    void isRunByThePlatform() {
        this.open("a.xini", SCRIPT);
        final PsiElement name = ReadAction.computeBlocking(
                () -> this.ide().getFile().findElementAt(SCRIPT.indexOf("n =")));
        assertTrue(LanguageRefactoringSupport.getInstance().allForLanguage(XiniPsiLanguage.INSTANCE).stream()
                .anyMatch(support -> ReadAction.computeBlocking(() -> support.isAvailable(name))));
    }

    @Test
    @DisplayName("applies the change of the list")
    void appliesTheChange() {
        this.open("a.xini", SCRIPT);
        final IntentionAction offer = new Offer();
        IntentionManager.getInstance().addAction(offer);
        this.atEnd(() -> IntentionManager.getInstance().unregisterIntention(offer));
        this.inline(false);
        assertEquals("k = ${ 2 }", this.text());
        assertEquals(0, this.messages.get());
    }

    @Test
    @DisplayName("changes nothing and says why when the list has no change")
    void saysWhyNot() {
        this.open("a.xini", SCRIPT);
        this.inline(true);
        assertEquals(SCRIPT, this.text());
        assertEquals(1, this.messages.get());
    }

    /**
     * Reports whether the name at a place of the open file can be inlined.
     *
     * @param place the place
     * @return what the handler says
     */
    private boolean canInline(final int place) {
        return ReadAction.computeBlocking(() -> {
            final PsiElement element = this.ide().getFile().findElementAt(place);
            return element != null && new XiniInlineHandler().canInlineElement(element);
        });
    }

    /**
     * Inlines the variable of the open file, and counts the messages at the caret.
     *
     * @param message whether a message is expected in place of a change
     */
    private void inline(final boolean message) {
        final MessageBusConnection shown = this.ide().getProject().getMessageBus().connect();
        this.atEnd(shown::disconnect);
        shown.subscribe(EditorHintListener.TOPIC, new EditorHintListener() {
            @Override
            public void hintShown(@NotNull final Editor editor, @NotNull final LightweightHint hint, final int flags,
                                  @NotNull final HintHint place) {
                XiniInlineTest.this.messages.incrementAndGet();
            }
        });
        final int name = SCRIPT.indexOf("n =");
        assertTrue(this.canInline(name));
        this.run(() -> {
            this.editor().getCaretModel().moveToOffset(name);
            new XiniInlineHandler().inlineElement(this.ide().getProject(), this.editor(),
                    this.ide().getFile().findElementAt(name));
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (message ? this.messages.get() == 0 : this.editor().getDocument().getText().equals(SCRIPT)) {
                assertFalse(System.nanoTime() > end, "no answer in time");
                PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
                Thread.onSpinWait();
            }
        });
    }

    /**
     * An entry of the list of Alt+Enter in the place of the one that comes from the language server.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Offer implements IntentionAction {

        @Override
        @NotNull
        public String getText() {
            return "Inline variable";
        }

        @Override
        @NotNull
        public String getFamilyName() {
            return "Inline variable";
        }

        @Override
        public boolean isAvailable(@NotNull final Project project, final Editor editor, final PsiFile file) {
            return true;
        }

        @Override
        public void invoke(@NotNull final Project project, final Editor editor, final PsiFile file) {
            editor.getDocument().setText("k = ${ 2 }");
        }

        @Override
        public boolean startInWriteAction() {
            return true;
        }
    }
}
