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
import com.intellij.lang.LanguageSurrounders;
import com.intellij.lang.surroundWith.SurroundDescriptor;
import com.intellij.lang.surroundWith.Surrounder;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.HintHint;
import com.intellij.ui.LightweightHint;
import com.intellij.util.messages.MessageBusConnection;
import de.splatgames.aether.xini.intellij.XiniSurroundDescriptor;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests what Code | Surround With asks the language server about.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Surround With")
class XiniSurroundTest extends EditorTest {

    /**
     * A script in which a {@code todo()} of its author stands behind the statements to surround.
     */
    private static final String OWN_TODO = "k = ${ a(); b(); todo(); 1 }";

    /**
     * How many messages the editor has shown.
     */
    private final AtomicInteger messages = new AtomicInteger();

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

    @Test
    @DisplayName("selects the condition that the change wrote")
    void selectsTheWrittenCondition() {
        this.open("a.xini", OWN_TODO);
        final TextRange condition = this.surround(new Offer(() -> true, text -> {
            text.insertString(16, " }");
            text.insertString(7, "if todo() { ");
        }), false);
        assertEquals("k = ${ if todo() { a(); b(); } todo(); 1 }", this.text());
        assertEquals(new TextRange(10, 16), condition);
        assertEquals(0, this.messages.get());
    }

    @Test
    @DisplayName("leaves a todo() alone that the change did not write")
    void leavesTheOwnTodoAlone() {
        this.open("a.xini", OWN_TODO);
        final TextRange condition = this.surround(new Offer(() -> true, text -> text.insertString(7, "{} ")), false);
        assertEquals("k = ${ {} a(); b(); todo(); 1 }", this.text());
        assertNull(condition);
    }

    @Test
    @DisplayName("selects nothing and says so when the change writes nothing")
    void saysThatNothingWasWritten() {
        this.open("a.xini", OWN_TODO);
        assertNull(this.surround(new Offer(() -> true, text -> { }), false));
        assertEquals(OWN_TODO, this.text());
        assertEquals(1, this.messages.get());
    }

    @Test
    @DisplayName("changes nothing and says so when another part is selected by now")
    void keepsToItsSelection() {
        this.open("a.xini", OWN_TODO);
        assertNull(this.surround(new Offer(() -> true, text -> text.insertString(7, "if todo() {} ")), true));
        assertEquals(OWN_TODO, this.text());
        assertEquals(1, this.messages.get());
    }

    @Test
    @DisplayName("keeps the menu waiting only for a moment")
    void doesNotKeepTheMenuWaiting() {
        this.open("a.xini", OWN_TODO);
        final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        this.register(new Offer(() -> {
            while (System.nanoTime() < until) {
                ProgressManager.checkCanceled();
                Thread.onSpinWait();
            }
            return true;
        }, text -> { }));
        this.run(() -> this.editor().getSelectionModel().setSelection(7, 16));
        final PsiElement[] ends = this.elements(7, 16);
        assertFalse(ReadAction.computeBlocking(
                () -> new XiniSurroundDescriptor().getSurrounders()[0].isApplicable(ends)));
    }

    /**
     * Surrounds {@code a(); b();} in the open file, and counts the messages at the caret.
     *
     * @param offer what the list of Alt+Enter offers
     * @param elsewhere whether another part is selected between the menu and the change
     * @return what the platform is to select, or {@code null}
     */
    @Nullable
    private TextRange surround(@NotNull final Offer offer, final boolean elsewhere) {
        this.register(offer);
        this.messages.set(0);
        final MessageBusConnection shown = this.ide().getProject().getMessageBus().connect();
        this.atEnd(shown::disconnect);
        shown.subscribe(EditorHintListener.TOPIC, new EditorHintListener() {
            @Override
            public void hintShown(@NotNull final Editor editor, @NotNull final LightweightHint hint, final int flags,
                                  @NotNull final HintHint place) {
                XiniSurroundTest.this.messages.incrementAndGet();
            }
        });
        this.run(() -> this.editor().getSelectionModel().setSelection(7, 16));
        final PsiElement[] ends = this.elements(7, 16);
        final Surrounder entry = new XiniSurroundDescriptor().getSurrounders()[0];
        assertTrue(ReadAction.computeBlocking(() -> entry.isApplicable(ends)));
        assertEquals("if", entry.getTemplateDescription());
        final AtomicReference<TextRange> selected = new AtomicReference<>();
        this.run(() -> {
            if (elsewhere) {
                this.editor().getSelectionModel().setSelection(25, 26);
            }
            WriteCommandAction.runWriteCommandAction(this.ide().getProject(), () ->
                    selected.set(entry.surroundElements(this.ide().getProject(), this.editor(), ends)));
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });
        return selected.get();
    }

    /**
     * Puts an entry into the list of Alt+Enter until the test ends.
     *
     * @param offer the entry
     */
    private void register(@NotNull final Offer offer) {
        IntentionManager.getInstance().addAction(offer);
        this.atEnd(() -> IntentionManager.getInstance().unregisterIntention(offer));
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

    /**
     * An entry of the list of Alt+Enter in the place of the one that comes from the language server.
     *
     * @param available whether it is offered
     * @param change what it writes
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Offer(BooleanSupplier available, Consumer<Document> change) implements IntentionAction {

        @Override
        @NotNull
        public String getText() {
            return "Surround with 'if'";
        }

        @Override
        @NotNull
        public String getFamilyName() {
            return "Surround with 'if'";
        }

        @Override
        public boolean isAvailable(@NotNull final Project project, final Editor editor, final PsiFile file) {
            return this.available.getAsBoolean();
        }

        @Override
        public void invoke(@NotNull final Project project, final Editor editor, final PsiFile file) {
            this.change.accept(editor.getDocument());
        }

        @Override
        public boolean startInWriteAction() {
            return true;
        }
    }
}
