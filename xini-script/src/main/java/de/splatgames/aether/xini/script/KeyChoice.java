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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names one key or section that a script can write behind a section.
 *
 * <p>Values are immutable and thread-safe.
 *
 * @param name the segment, without quotes
 * @param key the key that the longer path selects, or {@code null} when it names a section only
 * @param section whether a section has the longer path
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniScriptQueries#KEY_CHOICES
 */
@ApiStatus.Experimental
public record KeyChoice(@NotNull String name, @Nullable ConfigurationTarget.Key key, boolean section) {

    /**
     * Rejects a missing name.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyChoice {
        Objects.requireNonNull(name, "name");
    }
}
