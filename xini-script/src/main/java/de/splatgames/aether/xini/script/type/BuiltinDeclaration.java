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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names the place in the standard library where a built-in is declared.
 *
 * <p>The ranges count UTF-16 units of the text that {@code LibraryTexts.find(source)} returns. For a variant of an enum
 * the {@code range} is that of the whole enum and the {@code name} that of the variant.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param source identity of the library file, such as {@code xini:prelude/collections/list}
 * @param range range from the first line of the documentation or of the attributes to the closing mark
 * @param name range of the declared name, inside {@code range}
 * @author Erik Pförtner
 * @since 0.2.0
 * @see BuiltinSignatures
 */
@ApiStatus.Experimental
public record BuiltinDeclaration(@NotNull ResourceId source, @NotNull TextRange range, @NotNull TextRange name) {

    /**
     * Rejects missing parts and a name outside the declaration.
     *
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} does not lie in {@code range}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BuiltinDeclaration {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(name, "name");
        if (!range.contains(name)) {
            throw new IllegalArgumentException("the name " + name + " does not lie in the declaration " + range);
        }
    }
}
