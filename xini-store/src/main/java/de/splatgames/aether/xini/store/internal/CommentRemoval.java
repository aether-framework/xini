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

package de.splatgames.aether.xini.store.internal;

import org.jetbrains.annotations.ApiStatus;

/**
 * Selects which comments survive removal of a line item.
 *
 * <p>Documentation lines above the item, written {@code ///}, always leave with it: above the next item they would
 * document that one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ItemExtent#removal(CommentRemoval)
 */
@ApiStatus.Internal
@SuppressWarnings("ImmutableEnumChecker")
public enum CommentRemoval {

    /**
     * Removes the directly attached comment block, the item line and any same-line comment.
     */
    ATTACHED,

    /**
     * Keeps comments above the item and removes the complete item line including a same-line comment.
     */
    SAME_LINE,

    /**
     * Keeps comments above and on the item line, turning a same-line comment into its own indented comment line.
     */
    NONE
}
