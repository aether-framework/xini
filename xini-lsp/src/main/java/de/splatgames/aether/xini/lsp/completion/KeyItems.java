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
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * What may start a key line: the modifiers.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeyItems {

    /**
     * Prevents construction of the source.
     */
    private KeyItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists what may stand at the start of a key line.
     *
     * @param at the caret, or {@code null} to get the modifiers only
     * @param caret the start of the line
     * @return the items in their order
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@Nullable final LoadedCaret at,
                                                    @NotNull final CaretContext.KeyStart caret) {
        return caret.parent().isRoot() ? FixedItems.modifiers(caret.modifiers()) : List.of();
    }

    /**
     * Builds the documentation of a key.
     *
     * @param context the context of the request
     * @param item the data of the item
     * @return {@code null}, as no item names a key
     */
    @Nullable
    static Markup documentation(@NotNull final FeatureContext context, @NotNull final ItemData item) {
        return null;
    }
}
