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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns the places of one answer into addresses and positions, reading the lines of each file once.
 *
 * <h2>Thread safety</h2>
 * Used by the thread of one request.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class Places {

    /**
     * The context of the request.
     */
    @NotNull
    private final LspRequestContext context;

    /**
     * The files used so far.
     */
    @NotNull
    private final Map<FileId, Target> targets = new HashMap<>();

    /**
     * Creates a converter.
     *
     * @param context the context of the request
     * @throws NullPointerException if {@code context} is {@code null}
     */
    Places(@NotNull final LspRequestContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Converts one place.
     *
     * @param place the place in a file that a load of this revision read
     * @return its location
     */
    @NotNull
    LspLocation location(@NotNull final FileRange place) {
        final Target target = this.targets.computeIfAbsent(place.file(), file -> new Target(this.context.uriOf(file),
                Objects.requireNonNull(this.context.positions(file), "a file that was read has a text")));
        return new LspLocation(target.uri(), target.positions().toRange(place.range()));
    }

    /**
     * Returns the files of all places so far.
     *
     * @return the files, each once
     */
    @NotNull
    @Unmodifiable
    Set<FileId> files() {
        return Set.copyOf(this.targets.keySet());
    }

    /**
     * A file that an answer names.
     *
     * @param uri its address in the client's spelling
     * @param positions converts its offsets
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Target(@NotNull String uri, @NotNull PositionConverter positions) {
    }
}
