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
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A place that keeps a name from being changed.
 *
 * @param file the file of the place
 * @param range the range in the text of the file
 * @param host the same range as the editor knows it, or {@code null} when it does not know it
 * @param reason why the name cannot be changed, one line
 * @param firm whether the place stays in the way even if another load knows what it means
 * @author Erik Pförtner
 * @since 0.2.0
 */
record NameObstacle(@NotNull ResourceId file, @NotNull TextRange range, @Nullable FileRange host,
                    @NotNull String reason, boolean firm) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a required argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    NameObstacle {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns the refusal that tells the user about the place.
     *
     * @return the refusal, with the place when the editor knows it
     */
    @NotNull
    RenameRefusal refusal() {
        final RenameRefusal refusal = RenameRefusal.of(this.reason);
        return this.host == null ? refusal : refusal.withPlace(this.host);
    }
}
