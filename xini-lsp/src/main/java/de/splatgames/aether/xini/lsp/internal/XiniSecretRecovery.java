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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies secret entries whose recovered key could instead be value text.
 *
 * <p>An unrecognized modifier before a recovered key makes the parser unable to distinguish an intended key from a
 * value that followed the secret modifier. Syntax features must omit that recovered text rather than publish it as a
 * key or diagnostic argument.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class XiniSecretRecovery {

    /**
     * Prevents construction of the recovery predicate namespace.
     *
     * @throws AssertionError always
     */
    private XiniSecretRecovery() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a secret entry has an unrecognized or malformed modifier beside its recovered key.
     *
     * @param entry parsed entry
     * @return {@code true} when the recovered key must not be published
     */
    static boolean hasAmbiguousKey(@NotNull final EntryView entry) {
        boolean secret = false;
        boolean malformed = false;
        for (final ModifierView modifier : entry.modifiers()) {
            secret |= modifier.keyword() == XiniKind.SECRET;
            malformed |= !modifier.isWellFormed();
        }
        return secret && malformed;
    }
}
