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

package de.splatgames.aether.xini.script.name;

import org.jetbrains.annotations.ApiStatus;

/**
 * Describes the resolution tier through which a script symbol was reached.
 *
 * <p>The edge is descriptive metadata of a successful or inaccessible lookup. A missing lookup has no edge. Enum values
 * are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptScopes.Lookup
 */
@ApiStatus.Experimental
public enum XiniEdge {
    /**
     * A block-local binding; reserved until local scopes are available.
     */
    LEXICAL,
    /**
     * An item or conditional symbol declared for the queried file.
     */
    FILE,
    /**
     * A local binding introduced by a {@code use} item.
     */
    IMPORT,
    /**
     * An explicitly qualified item of a visible named file.
     */
    MODULE,
    /**
     * An included-file route; reserved because unqualified item lookup does not cross includes.
     */
    INCLUDE,
    /**
     * A declaration supplied by the language prelude.
     */
    PRELUDE
}
