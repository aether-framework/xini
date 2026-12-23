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

package de.splatgames.aether.xini.lsp.rename;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.xini.lsp.navigation.Renames;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Renames what a XINI file declares.
 *
 * <p>Either every place in every file that reads the name changes, or nothing does and the refusal names the place that
 * is in the way. Broken files never lead to an exception; only a cancellation passes through.
 *
 * <h2>Thread safety</h2>
 * The shared instance has no state and can be used from any thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class XiniRename implements RenameProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniRename INSTANCE = new XiniRename();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniRename() {
    }

    /**
     * Finds the name at a caret.
     *
     * @param context the context of the request
     * @param offset the caret in UTF-16 units
     * @return the name to edit, a refusal for a name that somebody else owns, or {@code null} when nothing at the caret
     *         can be renamed
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public RenamePreparation prepare(@NotNull final FeatureContext context,
                                     @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return Renames.prepare(context, offset);
    }

    /**
     * Computes every change of the rename, or refuses it.
     *
     * @param context the context of the request
     * @param target the target that the preparation found
     * @param newName the name that the user typed
     * @return an edit with every change in every file, or a refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                               @NotNull final String newName) {
        return Renames.rename(context, target, newName);
    }
}
