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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FileRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The places that one search has found so far, each one once.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UsesFound {

    /**
     * The uses, with whether each stands in a branch that is not active.
     */
    @NotNull
    private final Map<FileRange, Boolean> uses = new LinkedHashMap<>();

    /**
     * The declarations, in the same form.
     */
    @NotNull
    private final Map<FileRange, Boolean> declarations = new LinkedHashMap<>();

    /**
     * Creates an empty collection.
     */
    UsesFound() {
    }

    /**
     * Adds a place unless it is there or the collection is full.
     *
     * @param range the place
     * @param inactive whether it stands in a branch that is not active
     * @param declaration whether it declares the name
     */
    void add(@NotNull final FileRange range, final boolean inactive, final boolean declaration) {
        final Map<FileRange, Boolean> places = declaration ? this.declarations : this.uses;
        if (places.size() < XiniReferences.MAX_REFERENCES) {
            places.putIfAbsent(range, inactive);
        }
    }

    /**
     * Reports whether no further use is taken.
     *
     * @return whether as many uses as one search lists were found
     */
    boolean isFull() {
        return this.uses.size() >= XiniReferences.MAX_REFERENCES;
    }

    /**
     * Lists the places.
     *
     * @param withDeclarations whether the declarations are listed
     * @return the uses and then the declarations, as many as one search lists
     */
    @NotNull
    @Unmodifiable
    List<NameUses.Place> places(final boolean withDeclarations) {
        final List<NameUses.Place> places = new ArrayList<>();
        this.uses.forEach((range, inactive) -> places.add(new NameUses.Place(range, inactive)));
        if (withDeclarations) {
            this.declarations.forEach((range, inactive) -> places.add(new NameUses.Place(range, inactive)));
        }
        return List.copyOf(places.subList(0, Math.min(places.size(), XiniReferences.MAX_REFERENCES)));
    }
}
