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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies a method or an associated function by the type that declares it and its name.
 *
 * <p>A method is no item of its own; its name is unique among the methods of its type.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param owner the struct or enum the method belongs to
 * @param name the normalised name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HirMethod
 */
@ApiStatus.Experimental
public record MethodRef(@NotNull XiniSymbol.Item owner, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or {@code name} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MethodRef {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        if (owner.kind() != ItemKind.STRUCT && owner.kind() != ItemKind.ENUM) {
            throw new IllegalArgumentException("a method belongs to a struct or an enum, not to " + owner.kind());
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a method has a name");
        }
    }
}
