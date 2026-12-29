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

import org.jetbrains.annotations.Contract;

/**
 * Classifies whether and how a resolved XINI value can be changed.
 *
 * <p>The verdict separates persistent source limitations from language and policy restrictions. Enum constants are
 * immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum XiniWritability {

    /**
     * The value can be persisted.
     */
    WRITABLE,
    /**
     * The value can change only in the live state.
     */
    VOLATILE_ONLY,
    /**
     * A read-only modifier prevents the change.
     */
    READ_ONLY,
    /**
     * Executable source prevents an ordinary set.
     */
    COMPUTED,
    /**
     * The source is a class-path or host resource.
     */
    SOURCE_IS_RESOURCE,
    /**
     * The source or its directory cannot be written.
     */
    SOURCE_NOT_WRITABLE,
    /**
     * The source bytes cannot be reproduced in their charset.
     */
    SOURCE_NOT_REPRODUCIBLE,
    /**
     * The configured write policy refused the change.
     */
    REFUSED_BY_POLICY;

    /**
     * Reports whether a set operation can proceed in some form.
     *
     * @return {@code true} for persistent and volatile-only changes
     */
    @Contract(pure = true)
    public boolean canSet() {
        return this == WRITABLE || this == VOLATILE_ONLY;
    }

    /**
     * Reports whether this verdict can directly describe one source file.
     *
     * @return {@code true} for writable and the three source limitations
     */
    @Contract(pure = true)
    public boolean isSourceVerdict() {
        return this == WRITABLE || this == SOURCE_IS_RESOURCE || this == SOURCE_NOT_WRITABLE
                || this == SOURCE_NOT_REPRODUCIBLE;
    }
}
