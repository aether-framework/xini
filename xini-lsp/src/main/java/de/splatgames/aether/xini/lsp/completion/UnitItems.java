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

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Units of the type of a value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UnitItems {

    /**
     * Prevents construction of the source.
     */
    private UnitItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the units that the type of the caret's key has.
     *
     * @param at the caret
     * @param caret the unit behind a number
     * @return the items in the order of the type, empty for a key whose declared type has no units
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@NotNull final LoadedCaret at,
                                                    @NotNull final CaretContext.UnitName caret) {
        for (final Declaration key : at.own(XiniModelQueries.FILE_ENTRIES).writtenKeys()) {
            if (caret.entry().range().contains(key.keySpan().start())) {
                final List<CompletionItem> items = new ArrayList<>();
                for (final Map.Entry<String, String> unit : ItemTexts.units(at.load(), key).entrySet()) {
                    final CompletionItem item = CompletionItem.of(unit.getKey(), CompletionKind.UNIT);
                    items.add(unit.getValue().isEmpty() ? item : item.withDetail(unit.getValue()));
                }
                return List.copyOf(items);
            }
        }
        return List.of();
    }
}
