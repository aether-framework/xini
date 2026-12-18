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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.script.internal.graph.ItemMentions;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;

/**
 * Tells what a checked script takes from files.
 *
 * <p>A reference is a key that the script reads, a quantity type or unit it names, or a declaration of a file such as
 * a function, a constant, a structure or an enumeration. Built-in functions, host functions, host constants and
 * capabilities are no references: the host supplies them again. Only the names in the script itself are returned,
 * not those of the items it calls in turn.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptMentions {

    /**
     * Prevents construction of the stateless namespace.
     */
    private ScriptMentions() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists what a checked script takes from files.
     *
     * <p>A read of a key is a {@link ScriptReference.Key} only when the definition it reads is the one that
     * {@code winner} accepts; a read of a {@code local} key, of a key of a named file and of a section is
     * {@link ScriptReference.Unsupported}.
     *
     * @param script the checked script of a key
     * @param cancellation the cancellation token polled during the walk
     * @param winner tells whether a file holds the definition of a key that the configuration uses
     * @return the references in the order of their first mention in the source, each description once
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<ScriptReference> of(@NotNull final CheckedScript script,
                                           @NotNull final Cancellation cancellation,
                                           @NotNull final BiPredicate<XiniPath, ResourceId> winner) {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(winner, "winner");
        return List.copyOf(ItemMentions.of(script, cancellation, winner));
    }
}
