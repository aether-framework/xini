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

/**
 * Selects the grammar and semantics applied to one source file.
 *
 * <p>The level is resolved before lexing. An explicit API argument has priority, followed by a {@code #xini} marker,
 * the file extension and finally INI level. A loader profile may refine only an INI-level file.
 *
 * <p>The constant set is frozen. Values are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum XiniLevel {

    /**
     * Selects the frozen reference INI grammar or a host-selected INI loader profile.
     *
     * <p>Values are text, and directives, modifiers, types and scripts have no special meaning.
     */
    INI,

    /**
     * Selects the full XINI language.
     */
    XINI
}
