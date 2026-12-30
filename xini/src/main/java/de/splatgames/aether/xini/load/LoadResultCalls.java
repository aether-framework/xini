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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.state.SaveFiles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Answers the calls of {@link LoadResults} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadResultCalls implements LoadResults.Calls {

    /**
     * Creates the stateless implementation.
     */
    LoadResultCalls() {
        // Nothing to prepare.
    }

    /**
     * Creates one successful result from a published state.
     *
     * @param config loaded facade configuration
     * @param state published state behind the configuration
     * @return a new successful result
     */
    @NotNull
    @Override
    public XiniLoadResult loaded(@NotNull final XiniConfig config, @NotNull final PublishedState state) {
        return XiniLoadResult.loaded(config, state);
    }

    /**
     * Creates one failed result from an internal failure.
     *
     * @param failure complete safe failure
     * @return a new failed result
     */
    @NotNull
    @Override
    public XiniLoadResult failed(@NotNull final Failure failure) {
        return XiniLoadResult.failed(failure);
    }

    /**
     * Returns the place to which configurations save one file.
     *
     * @param source result, exception or files to ask
     * @param name already normalized name
     * @return live view of the named file
     */
    @NotNull
    @Override
    public SaveFiles.Slot slot(@NotNull final XiniMemoryFiles source, @NotNull final String name) {
        return source.slot(name);
    }

    /**
     * Reports whether a load may follow symbolic links.
     *
     * @param source limits of the load
     * @return {@code true} if links are followed
     */
    @Override
    public boolean followsSymbolicLinks(@NotNull final XiniLimits source) {
        return source.followsSymbolicLinks();
    }

    /**
     * Creates a failed result from an existing load exception.
     *
     * @param failure immutable exception state
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniLoadResult failed(@NotNull final XiniLoadException failure) {
        return XiniLoadResult.ofException(failure);
    }

    /**
     * Returns the bytes a set of memory files holds under a name.
     *
     * @param source memory files to ask
     * @param name already normalized name
     * @return the stored array itself, or {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Override
    public byte @Nullable [] stored(@NotNull final XiniMemoryFiles source, @NotNull final String name) {
        return source.storedBytes(name);
    }
}
