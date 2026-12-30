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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Set;

/**
 * Presents value-free facts about one prospective change to a write policy.
 *
 * <p>The request remains valid after a policy callback returns and never exposes the requested value. Implementations
 * are immutable and thread-safe; the interface is not user-implementable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWritePolicy
 */
@ApiStatus.NonExtendable
@ApiStatus.Experimental
public interface XiniWriteRequest {

    /**
     * Returns the requested operation.
     *
     * @return operation kind
     */
    @NotNull
    Kind kind();

    /**
     * Returns the absolute key path.
     *
     * @return non-root path
     */
    @NotNull
    XiniPath path();

    /**
     * Returns the winning definition's file.
     *
     * @return defining file, or {@code null} for an insertion
     */
    @Nullable
    XiniFileImage definingFile();

    /**
     * Returns every active defining file in descending precedence.
     *
     * @return immutable files, empty for an insertion
     */
    @NotNull
    @Unmodifiable
    List<XiniFileImage> definingFiles();

    /**
     * Returns the planner's default target.
     *
     * @return target file, or {@code null} when no default exists
     */
    @Nullable
    XiniFileImage defaultTarget();

    /**
     * Returns graph files with the root first and then descending precedence.
     *
     * @return immutable graph file list
     */
    @NotNull
    @Unmodifiable
    List<XiniFileImage> files();

    /**
     * Returns the cached source verdict for one graph file.
     *
     * @param file graph file to inspect
     * @return one source verdict
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if its resource is outside this load graph
     */
    @NotNull
    XiniWritability writability(@NotNull final XiniFileImage file);

    /**
     * Returns effective modifiers of the key or insertion section.
     *
     * @return immutable modifier set
     */
    @NotNull
    @Unmodifiable
    Set<XiniModifier> modifiers();

    /**
     * Enumerates operations presented to a write policy.
     *
     * <p>Constants are immutable and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    enum Kind {
        /**
         * Change an ordinary definition.
         */
        UPDATE,
        /**
         * Insert a definition for an absent key.
         */
        INSERT,
        /**
         * Remove all active definitions.
         */
        REMOVE,
        /**
         * Replace a computed definition with a literal.
         */
        REPLACE_SCRIPT
    }
}
