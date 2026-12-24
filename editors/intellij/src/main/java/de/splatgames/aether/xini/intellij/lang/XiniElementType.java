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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;

/**
 * The element type of one XINI kind.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniElementTypes
 */
final class XiniElementType extends IElementType {

    /**
     * Kind the type stands for.
     */
    @NotNull
    private final SyntaxKind kind;

    /**
     * Registers the type of a kind under the kind's name.
     *
     * @param kind kind the type stands for
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    XiniElementType(@NotNull final SyntaxKind kind) {
        super(kind.name(), XiniPsiLanguage.INSTANCE);
        this.kind = kind;
    }

    /**
     * Returns the kind the type stands for.
     *
     * @return the kind of the parser
     */
    @NotNull
    SyntaxKind kind() {
        return this.kind;
    }
}
