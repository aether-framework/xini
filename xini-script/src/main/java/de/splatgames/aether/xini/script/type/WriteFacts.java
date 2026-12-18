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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes which marks of a key restrict its writers.
 *
 * <p>The facts contain no value of the configuration. They change only when a definition of the key or one of its marks
 * does.
 *
 * @param readOnly whether a definition of the path is {@code read-only}
 * @param finalIn the file whose {@code final} definition supplies the value, or {@code null} if it is not {@code final}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeyFacts
 */
@ApiStatus.Experimental
public record WriteFacts(boolean readOnly, @Nullable ResourceId finalIn) {

    /**
     * Facts of a key that every {@code mut fn} may write.
     */
    @NotNull
    public static final WriteFacts OPEN = new WriteFacts(false, null);

    /**
     * Reports whether {@code final} forbids a file to write the key.
     *
     * @param file the file that contains the script
     * @return {@code true} if another file made the key {@code final}
     */
    public boolean isFinalFor(@NotNull final ResourceId file) {
        return this.finalIn != null && !this.finalIn.equals(file);
    }
}
