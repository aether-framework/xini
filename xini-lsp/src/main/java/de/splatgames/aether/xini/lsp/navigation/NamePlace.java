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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * One place that a rename writes: the token of the name and the text that takes its place.
 *
 * <p>A shorthand such as {@code Point { x }} names a field and a local at once. When only one of them is renamed, the
 * token becomes the long form {@code x: y}, in which the field comes first.
 *
 * @param file the file of the name
 * @param range the range of the token in the text of the file
 * @param replacement the text that is written instead
 * @param pair whether the replacement is the long form of a shorthand
 * @param host the same range as the editor knows it
 * @author Erik Pförtner
 * @since 0.2.0
 */
record NamePlace(@NotNull ResourceId file, @NotNull TextRange range, @NotNull String replacement, boolean pair,
                 @NotNull FileRange host) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    NamePlace {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(replacement, "replacement");
        Objects.requireNonNull(host, "host");
    }

    /**
     * Returns what a site needs when its target gets another name.
     *
     * @param load the load of the site
     * @param site a site of the target
     * @param target the renamed target
     * @param oldName the normalized name that the target has
     * @param newName the name that it gets
     * @return the place, or {@code null} when the site names the target by another word, such as {@code Self}, or the
     *         editor does not know the place
     */
    @Nullable
    static NamePlace of(@NotNull final NavigationLoad load, @NotNull final Site site, @NotNull final NameTarget target,
                        @NotNull final String oldName, @NotNull final String newName) {
        final Span span = site.nameSpan();
        final String written = load.text(site.file(), span);
        final FileRange host = load.load().locate(span);
        if (host == null || !ScriptIdentifiers.normalize(written).equals(oldName)) {
            return null;
        }
        final boolean pair = (target instanceof NameTarget.FieldTarget || target instanceof NameTarget.LocalTarget)
                && load.index(site.file()).isShorthand(span);
        final String replacement = !pair ? newName
                : target instanceof NameTarget.FieldTarget ? newName + ": " + written : written + ": " + newName;
        return new NamePlace(site.file(), span.range(), replacement, pair, host);
    }

    /**
     * Returns how much longer the text gets by the replacement.
     *
     * @return the difference in UTF-16 units, negative when the text gets shorter
     */
    int delta() {
        return this.replacement.length() - this.range.length();
    }
}
