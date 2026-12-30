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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * One text of a library module.
 *
 * <p>A module is a folder of parts. The part {@code module} describes the module, the others hold its declarations. The
 * identity of a part is the id of the module and the path of the part, such as {@code xini:clock/time} and
 * {@code xini:prelude/collections/list}. Immutable and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @param resource identity of the part, with the scheme {@code xini}
 * @param module id of the module the part belongs to, such as {@code prelude}
 * @param text the text as written, with lines that end in U+000A; offsets into it count UTF-16 code units
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryTexts
 */
@ApiStatus.Experimental
public record LibraryPart(@NotNull ResourceId resource, @NotNull String module, @NotNull String text) {

    /**
     * Rejects missing components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LibraryPart {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Describes the part by its identity and the length of its text. The text itself would fill pages.
     *
     * @return the bounded description
     */
    @Override
    @NotNull
    public String toString() {
        return "LibraryPart[" + this.resource.canonical() + ", " + this.text.length() + " characters]";
    }
}
