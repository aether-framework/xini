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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * What may stand at a caret in a script.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptItemsSource {

    /**
     * Prevents construction of the source.
     */
    private ScriptItemsSource() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists what may stand at the caret.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what stands around the caret
     * @return the answer, empty so far
     */
    @NotNull
    static CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final CaretContext.ScriptName caret) {
        return CompletionList.of(caret.word(), List.of());
    }
}
