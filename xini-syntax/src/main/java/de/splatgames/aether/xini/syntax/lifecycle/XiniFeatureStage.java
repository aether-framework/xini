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
package de.splatgames.aether.xini.syntax.lifecycle;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * Names the stage a feature has in one release.
 *
 * <p>{@link #EXPERIMENTAL} and {@link #PREVIEW} are the unfinished stages a file may request with a
 * {@code #feature} line; {@link #STABLE} and {@link #DEPRECATED} features need no request; {@link #WITHDRAWN} and
 * {@link #REMOVED} are ends, and naming such a feature is an error that says when and why.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public enum XiniFeatureStage {

    /**
     * The feature may change incompatibly or disappear in the next release line, without replacement.
     */
    EXPERIMENTAL,

    /**
     * The feature is complete and expected to become stable; it may still change in the next release line.
     */
    PREVIEW,

    /**
     * The feature is part of a language version and keeps its meaning for every file that declares that version.
     */
    STABLE,

    /**
     * The feature still works and warns; it is removed only in a new major version.
     */
    DEPRECATED,

    /**
     * The feature was dropped before it became stable.
     */
    WITHDRAWN,

    /**
     * The feature was deprecated and is gone from the files that declare a new major version.
     */
    REMOVED;

    /**
     * Returns the stage as the word a {@code #feature} line and a message write.
     *
     * @return the lower-case stage name, for example {@code preview}
     */
    @NotNull
    @Contract(pure = true)
    public String word() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reports whether a file may request a feature of this stage with a {@code #feature} line.
     *
     * @return {@code true} for {@link #EXPERIMENTAL} and {@link #PREVIEW}
     */
    @Contract(pure = true)
    public boolean unfinished() {
        return this == EXPERIMENTAL || this == PREVIEW;
    }
}
