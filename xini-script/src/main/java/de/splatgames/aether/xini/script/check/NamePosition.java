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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import org.jetbrains.annotations.NotNull;

/**
 * Names what the place of a name needs, which decides where the name is looked up and which other names would be
 * correct there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
enum NamePosition {
    /**
     * The name is read as a value.
     */
    VALUE(XiniNamespace.VALUE, "value"),
    /**
     * The name is called.
     */
    CALL(XiniNamespace.VALUE, "value"),
    /**
     * The name is assigned.
     */
    ASSIGN(XiniNamespace.VALUE, "value"),
    /**
     * The name of a constant or of a variant without fields in a pattern.
     */
    CONSTANT(XiniNamespace.VALUE, "value"),
    /**
     * The name before the parentheses of a pattern.
     */
    TUPLE_PATTERN(XiniNamespace.VALUE, "value"),
    /**
     * The name stands for a field and for its value at once, so no other name can replace it.
     */
    SHORTHAND(XiniNamespace.VALUE, "value"),
    /**
     * The name of a struct before its fields.
     */
    STRUCT(XiniNamespace.TYPE, "struct"),
    /**
     * The name of a type before one of its members.
     */
    OWNER(XiniNamespace.TYPE, "type");

    /**
     * Namespace of the name.
     */
    @NotNull private final XiniNamespace namespace;
    /**
     * Phrase for the kind that the position needs.
     */
    @NotNull private final String wanted;

    /**
     * Stores what the position needs.
     *
     * @param namespace the namespace of the name
     * @param wanted the kind that the position needs, for a report
     */
    NamePosition(@NotNull final XiniNamespace namespace, @NotNull final String wanted) {
        this.namespace = namespace;
        this.wanted = wanted;
    }

    /**
     * Returns the namespace in which the name is looked up.
     *
     * @return the namespace
     */
    @NotNull
    XiniNamespace namespace() {
        return this.namespace;
    }

    /**
     * Returns the kind that the position needs.
     *
     * @return the phrase for a report
     */
    @NotNull
    String wanted() {
        return this.wanted;
    }

    /**
     * Reports whether an item of a kind would be correct at the position.
     *
     * @param kind the kind of the item
     * @return {@code true} if its name could stand there
     */
    boolean accepts(@NotNull final ItemKind kind) {
        return switch (this) {
            case VALUE -> kind == ItemKind.CONST || kind == ItemKind.FN;
            case CALL -> kind == ItemKind.FN;
            case CONSTANT -> kind == ItemKind.CONST;
            case ASSIGN, TUPLE_PATTERN, SHORTHAND -> false;
            case STRUCT -> kind == ItemKind.STRUCT;
            case OWNER -> kind.namespace() == XiniNamespace.TYPE;
        };
    }
}
