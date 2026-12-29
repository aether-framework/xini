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

package de.splatgames.aether.xini.syntax;

import org.jetbrains.annotations.ApiStatus;

/**
 * Selects how script bodies are represented in a syntax tree.
 *
 * <p>All choices preserve identical tree text and the same source tokens. Structured parsing may represent jointly
 * adjacent operator tokens as one synthetic token. The choices differ only in whether script tokens are organized into
 * expression, statement and item nodes and whether script syntax diagnostics are raised. Values are immutable and
 * thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public enum ScriptStructure {

    /**
     * Parses script bodies into expression, statement and item nodes.
     */
    STRUCTURED,

    /**
     * Keeps script tokens flat below each body node and suppresses script syntax diagnostics.
     *
     * <p>Lexical diagnostics remain enabled. This is the default of {@link XiniParseOptions#defaults()}.
     */
    OPAQUE,

    /**
     * Uses structured bodies exactly when the first decisive header scripts directive requests {@code allow}.
     *
     * <p>The first direct {@code #scripts} child of the header decides only when it occurs before any conditional
     * group or malformed header child, has no error child, and has the plain argument {@code allow}. A missing,
     * malformed, quoted, repeated, nested or later directive leaves bodies opaque. The marker version is not part of
     * this syntactic choice; loading rejects an unsupported version independently.
     */
    WHEN_HEADER_ALLOWS
}
