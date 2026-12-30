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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies what a run-time value does not carry itself: the names and the types of the fields of declared types, and
 * the modules of the files that declare types.
 *
 * <p>A {@link XiniVariant} holds the values of its fields in declared order and nothing about them. Whoever writes such
 * a value for a person needs the declaration. The answers for one type never change while values of a load exist.
 *
 * <h2>Thread safety</h2>
 * Asked only while a script is compiled, as {@code CompileSource} describes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see StructuralTexts
 */
@ApiStatus.Experimental
public interface ValueShapes {

    /**
     * Returns the variants of a struct or an enum.
     *
     * @param declaration accepted {@code struct} or {@code enum} item
     * @return one entry for a struct, and every variant in declared order for an enum
     * @throws IllegalArgumentException if the load has no such type
     */
    @NotNull
    @Unmodifiable
    List<TypeTable.Variant> variants(@NotNull final XiniSymbol.Item declaration);

    /**
     * Returns the module of the file that declares a type.
     *
     * @param type type term whose form is an atom
     * @return module name with its separators, or {@code null} for a built-in type and for a file without a module
     */
    @Nullable
    String moduleOf(@NotNull final CheckType type);
}
