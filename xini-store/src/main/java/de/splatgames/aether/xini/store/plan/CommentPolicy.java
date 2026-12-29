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

package de.splatgames.aether.xini.store.plan;

import org.jetbrains.annotations.ApiStatus;

/**
 * Selects which comments are removed together with a configuration entry.
 *
 * <p>The constants have the same names and order as
 * {@link de.splatgames.aether.xini.store.XiniSaveOptions.CommentRemoval}; callers map between the stable save option
 * and this document-layer policy by name. Blank lines are never removed. At INI level a semicolon or hash after a
 * value is part of that value rather than a same-line comment, so {@link #NONE} has the same effect as
 * {@link #SAME_LINE}. Constants are immutable and thread-safe.
 *
 * <p>Documentation lines above the entry, written {@code ///}, always leave with it: above the next entry they would
 * document that one.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public enum CommentPolicy {

    /**
     * Removes the entry line, its same-line comment and the directly attached comment block above it.
     */
    ATTACHED,

    /**
     * Removes the entry line and its same-line comment, while keeping attached comments above it.
     */
    SAME_LINE,

    /**
     * Removes only the entry and turns its same-line comment into a comment-only line.
     */
    NONE
}
