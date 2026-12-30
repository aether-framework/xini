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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * The places of a name and whether they are all.
 *
 * @param places the places that were found, each one once; every one of them is right, also when others are missing
 * @param reason why places may be missing, written for the user, or {@code null} when the list is complete
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public record NameUses(@NotNull @Unmodifiable List<Place> places, @Nullable String reason) {

    /**
     * The answer where no name stands.
     */
    @NotNull
    static final NameUses NONE = new NameUses(List.of(), null);

    /**
     * Copies the places.
     *
     * @throws NullPointerException if {@code places} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NameUses {
        places = List.copyOf(places);
    }

    /**
     * Reports whether every place is listed.
     *
     * @return whether there is no reason why one may be missing
     */
    public boolean isComplete() {
        return this.reason == null;
    }

    /**
     * One place of a name.
     *
     * @param range the place
     * @param inactive whether it stands in a branch of the preprocessor that is not active
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Place(@NotNull FileRange range, boolean inactive) {

        /**
         * Checks the place.
         *
         * @throws NullPointerException if {@code range} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Place {
            Objects.requireNonNull(range, "range");
        }
    }
}
