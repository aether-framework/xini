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

package de.splatgames.aether.xini.model.source;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;

/**
 * Identifies the resolver kind that supplied a loaded file.
 *
 * <p>The kind describes the answering resolver, not the resource identity's scheme. File-system, class-path and memory
 * members retain exact raw bytes, and so does a module of the standard library, which XINI reads from its own jar. A
 * host resolver supplies decoded text only. Writability is decided by the store
 * rather than by this classification.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFileImage#origin()
 */
@ApiStatus.Experimental
public enum OriginKind {

    /**
     * Indicates bytes read from the default file system by XINI's file-system resolver.
     */
    FILE,

    /**
     * Indicates bytes read from a class-path resource, which is never a write target.
     */
    CLASSPATH,

    /**
     * Indicates bytes read from XINI's in-memory file set.
     */
    MEMORY,

    /**
     * Indicates decoded text supplied by a host resolver, which is never a write target.
     */
    HOST,

    /**
     * Indicates a module of the standard library, read from XINI's own jar and never a write target.
     *
     * @since 0.2.0
     */
    LIBRARY;

    /**
     * Reports whether XINI observed the exact source bytes.
     *
     * @return {@code true} for file-system, class-path, XINI memory and standard library origins
     */
    @Contract(pure = true)
    public boolean hasRawBytes() {
        return this != HOST;
    }
}
