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

package de.splatgames.aether.xini.intellij.check;

import com.intellij.codeInsight.hint.HintManagerImpl;
import com.intellij.openapi.editor.Editor;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Remembers the messages that the IDE shows at the caret. An IDE without a screen draws none of them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class RecordedHints extends HintManagerImpl {

    /**
     * Messages in the order in which they came.
     */
    @NotNull
    static final List<String> ERRORS = new CopyOnWriteArrayList<>();

    /**
     * Messages of the platform that nothing has taken away yet. Without a screen no hint tells whether it is visible.
     */
    @NotNull
    static final List<String> VISIBLE = new CopyOnWriteArrayList<>();

    /**
     * Creates the service.
     */
    public RecordedHints() {
    }

    /**
     * Remembers a message of the platform and passes it on.
     *
     * @param editor editor with the message
     * @param text the message
     */
    @Override
    public void showInformationHint(@NotNull final Editor editor, @NotNull final String text) {
        VISIBLE.add(text);
        super.showInformationHint(editor, text);
    }

    /**
     * Forgets the messages, because they are taken away.
     */
    @Override
    public void hideAllHints() {
        VISIBLE.clear();
        super.hideAllHints();
    }

    /**
     * Remembers an error and passes it on.
     *
     * @param editor editor with the message
     * @param text the message
     * @param first start of the place that it describes
     * @param last end of the place
     * @param position where the message stands
     * @param flags what closes it
     * @param timeout how long it stays, in milliseconds
     */
    @Override
    public void showErrorHint(@NotNull final Editor editor, @NotNull final String text, final int first,
                              final int last, final short position, final int flags, final int timeout) {
        ERRORS.add(text);
        super.showErrorHint(editor, text, first, last, position, flags, timeout);
    }
}
