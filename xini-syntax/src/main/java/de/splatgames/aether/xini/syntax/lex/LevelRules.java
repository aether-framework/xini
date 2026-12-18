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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Selects one language level's token rules without branching in the shared lexer adapter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
interface LevelRules {

    /**
     * Scans one token from an active lexer context.
     *
     * @param cx active lexer context
     * @return declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @NotNull
    XiniKind next(@NotNull final LexContext cx);
}
