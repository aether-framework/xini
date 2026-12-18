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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reaches the settled cells of a state from tests of other packages; the cells hold real secret values and are not
 * a view of production code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CellProbe {

    /**
     * Not instantiable.
     */
    private CellProbe() {
    }

    /**
     * Returns the settled cell of a key.
     *
     * @param cells cells of a state
     * @param key path of the key
     * @return the cell, or {@code null}
     */
    @Nullable
    public static ComputedCell settled(@NotNull final ComputedCells cells, @NotNull final XiniPath key) {
        return cells.settled(key);
    }
}
