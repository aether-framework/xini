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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * The place of a file where another {@code use} line belongs.
 *
 * <p>Two missing names of one file are imported at the same place, and two reports of the same name carry equal
 * changes.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @param offset the offset in the file
 * @param before the text between that offset and the {@code use} line
 * @param after the text behind the {@code use} line
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record UseSite(int offset, @NotNull String before, @NotNull String after) {

    /**
     * Rejects missing texts and an offset that no file has.
     *
     * @throws NullPointerException if a text is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UseSite {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
    }

    /**
     * Builds the change that adds an import.
     *
     * @param source the file
     * @param path the path of the name, {@code module::Name}
     * @param certain whether no other module has the name
     * @return the change
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Suggestion add(@NotNull final SourceId source, @NotNull final String path, final boolean certain) {
        final String line = "use " + Objects.requireNonNull(path, "path") + ";";
        final TextEdit edit = TextEdit.insert(source, this.offset, this.before + line + this.after);
        final String title = "Add `" + line + "`";
        return certain ? TextFixes.certain(title, edit) : TextFixes.likely(title, edit);
    }
}
