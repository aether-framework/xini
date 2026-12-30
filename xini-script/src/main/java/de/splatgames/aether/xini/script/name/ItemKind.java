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
import org.jetbrains.annotations.NotNull;

/**
 * Classifies declarations collected from a script item block.
 *
 * <p>Each kind fixes its lookup namespace, diagnostic phrase, and whether the language permits direct {@code pub}
 * visibility. Enum values are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public enum ItemKind {
    /**
     * A script function.
     */
    FN(XiniNamespace.VALUE, "function", true),
    /**
     * A typed script constant.
     */
    CONST(XiniNamespace.VALUE, "constant", true),
    /**
     * A named-field structure type.
     */
    STRUCT(XiniNamespace.TYPE, "struct", true),
    /**
     * An enumeration type.
     */
    ENUM(XiniNamespace.TYPE, "enum", true),
    /**
     * A transparent type alias.
     */
    TYPE_ALIAS(XiniNamespace.TYPE, "type alias", true),
    /**
     * A host function declaration.
     */
    EXTERN_FN(XiniNamespace.EXTERN, "host function", false),
    /**
     * A host capability request retained as descriptor data but never entered into a name-resolution scope.
     */
    EXTERN_CAPABILITY(XiniNamespace.EXTERN, "capability", false),
    /**
     * A quantity type, declared by a unit declaration outside the script blocks of its file.
     *
     * <p>Its items come from the unit declarations of every file of a load, whatever the permission mode of the
     * file is, and never from the script items of the file.
     */
    QUANTITY(XiniNamespace.TYPE, "quantity type", true);

    /**
     * Namespace selected by the kind.
     */
    @NotNull
    private final XiniNamespace namespace;
    /**
     * Stable diagnostic phrase.
     */
    @NotNull
    private final String phrase;
    /**
     * Whether direct public visibility is valid.
     */
    private final boolean publicKind;

    /**
     * Stores one declaration-kind contract.
     *
     * @param namespace lookup namespace
     * @param phrase stable diagnostic phrase
     * @param publicKind whether direct public visibility is valid
     */
    ItemKind(@NotNull final XiniNamespace namespace, @NotNull final String phrase, final boolean publicKind) {
        this.namespace = namespace;
        this.phrase = phrase;
        this.publicKind = publicKind;
    }

    /**
     * Returns the namespace in which this declaration kind participates.
     *
     * @return value, type, or external namespace
     */
    @NotNull
    public XiniNamespace namespace() {
        return this.namespace;
    }

    /**
     * Returns the singular lower-case phrase used by diagnostics.
     *
     * @return stable declaration-kind phrase
     */
    @NotNull
    public String phrase() {
        return this.phrase;
    }

    /**
     * Reports whether the language accepts {@code pub} directly on this declaration kind.
     *
     * @return whether direct public visibility is permitted
     */
    public boolean mayBePublic() {
        return this.publicKind;
    }
}
