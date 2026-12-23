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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Items in the order in which they are offered.
 *
 * <p>Items are added to a group. Closing the group puts the items that fit the place in front of the others and
 * appends the group to the list, so an item never leaves its group.
 *
 * <h2>Thread safety</h2>
 * A list serves one request and is not safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ItemList {

    /**
     * Items of the closed groups.
     */
    @NotNull
    private final List<CompletionItem> items = new ArrayList<>();

    /**
     * Items of the open group that fit the place.
     */
    @NotNull
    private final List<CompletionItem> fitting = new ArrayList<>();

    /**
     * Other items of the open group.
     */
    @NotNull
    private final List<CompletionItem> others = new ArrayList<>();

    /**
     * Creates an empty list.
     */
    ItemList() {
    }

    /**
     * Adds an item to the open group.
     *
     * @param item the item
     * @param fits whether its type is the one that the place asks for
     */
    void add(@NotNull final CompletionItem item, final boolean fits) {
        (fits ? this.fitting : this.others).add(item);
    }

    /**
     * Closes the group and keeps the order in which its items were added.
     */
    void close() {
        this.items.addAll(this.fitting);
        this.items.addAll(this.others);
        this.fitting.clear();
        this.others.clear();
    }

    /**
     * Closes the group and sorts its items by name.
     */
    void closeByName() {
        final Comparator<CompletionItem> byName = Comparator.comparing(CompletionItem::label, ItemData.BY_NAME);
        this.fitting.sort(byName);
        this.others.sort(byName);
        this.close();
    }

    /**
     * Keeps only the items that a test accepts, among the closed groups, unless it accepts none.
     *
     * @param test the test
     */
    void narrow(@NotNull final Predicate<CompletionItem> test) {
        this.close();
        final List<CompletionItem> accepted = this.items.stream().filter(test).toList();
        if (!accepted.isEmpty()) {
            this.items.retainAll(accepted);
        }
    }

    /**
     * Closes the group and returns every item.
     *
     * @return the items in their order
     */
    @NotNull
    @Unmodifiable
    List<CompletionItem> items() {
        this.close();
        return List.copyOf(this.items);
    }
}
