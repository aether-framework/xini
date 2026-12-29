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

package de.splatgames.aether.xini.call;

import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.CallResults;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Answers the calls of {@link CallResults} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CallResultCalls implements CallResults.Calls {

    /**
     * Creates the stateless implementation.
     */
    CallResultCalls() {
        // Nothing to prepare.
    }

    /**
     * Creates the result of a call that completed.
     *
     * @param value delivered value, or {@code null} for none
     * @param stats work the run used
     * @param writtenPaths keys the call wrote
     * @return the result
     */
    @NotNull
    @Override
    public XiniCallResult completed(@Nullable final XiniValue value, @NotNull final ScriptStats stats,
            @NotNull final List<XiniPath> writtenPaths) {
        return XiniCallResult.completed(value, stats, writtenPaths);
    }

    /**
     * Creates the result of a call that failed or was refused.
     *
     * @param thrown the exception the throwing form raises
     * @param stats work the run used
     * @return the result
     */
    @NotNull
    @Override
    public XiniCallResult failed(@NotNull final XiniException thrown, @NotNull final ScriptStats stats) {
        return XiniCallResult.failed(thrown, stats);
    }
}
