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
     * Lists the units that can stand behind the number at the caret: those with which the value is one of the declared
     * type of the key. A blank between the number and the caret is replaced with the unit, because a literal holds no
     * blank.
     *
     * @param at the caret
     * @param caret the unit behind a number
     * @return the items in the order of the type, empty for a key whose declared type has no units and behind a number
     *         that no unit completes
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@NotNull final LoadedCaret at,
                                                    @NotNull final CaretContext.UnitName caret) {
        for (final Declaration key : at.own(XiniModelQueries.FILE_ENTRIES).writtenKeys()) {
            if (caret.entry().range().contains(key.keySpan().start())) {
                final List<CompletionItem> items = new ArrayList<>();
                final String text = at.context().text().asString();
                final int word = caret.word().start();
                int end = word;
                while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t')) {
                    end--;
                }
                final int start = literalStart(text, end);
                if (start < 0) {
                    return List.of();
                }
                final String number = text.subSequence(start, end).toString();
                int unitStart = word;
                while (unitStart < caret.word().end()
                        && (text.charAt(unitStart) == ' ' || text.charAt(unitStart) == '\t')) {
                    unitStart++;
                }
                final String blanks = text.subSequence(end, unitStart).toString();
                for (final Map.Entry<String, String> unit : ItemTexts.units(at.load(), key).entrySet()) {
                    if (!ItemTexts.takes(at.load(), key, number + unit.getKey())) {
                        continue;
                    }
                    final CompletionItem plain = CompletionItem.of(unit.getKey(), CompletionKind.UNIT);
                    final CompletionItem item = blanks.isEmpty() ? plain : plain.withFilterText(blanks + unit.getKey());
                    final CompletionItem detailed = unit.getValue().isEmpty() ? item : item.withDetail(unit.getValue());
                    items.add(detailed.withDeprecated(ItemTexts.discouraged(unit.getKey(), unit.getValue())));
                }
                return List.copyOf(items);
            }
        }
        return List.of();
    }

    /**
     * Finds where the literal starts that ends in front of the unit.
     *
     * @param text the document
     * @param end the end of the literal
     * @return its start, or {@code -1} when something stands in front of it that makes it a part of a longer value
     */
    private static int literalStart(@NotNull final CharSequence text, final int end) {
        int start = end;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1))
                || "_.+-".indexOf(text.charAt(start - 1)) >= 0)) {
            start--;
        }
        int before = start;
        while (before > 0 && (text.charAt(before - 1) == ' ' || text.charAt(before - 1) == '\t')) {
            before--;
        }
        return before == 0 || "=:[,{\n\r".indexOf(text.charAt(before - 1)) >= 0 ? start : -1;
    }
}
