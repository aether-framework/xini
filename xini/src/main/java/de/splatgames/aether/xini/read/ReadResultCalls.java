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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Answers the calls of {@link ReadResults} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReadResultCalls implements ReadResults.Calls {

    /**
     * Creates the stateless implementation.
     */
    ReadResultCalls() {
        // Nothing to prepare.
    }

    /**
     * Creates a successful result with warning and note diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @param warnings safe warning and note diagnostics
     * @param plan live rendering plan
     * @return a new successful result
     */
    @NotNull
    @Override
    public <T> XiniResult<T> success(@NotNull final T value,
            @NotNull final List<XiniDiagnostic> warnings,
            @NotNull final RenderPlan plan) {
        return XiniResult.success(value, warnings, plan);
    }

    /**
     * Creates a successful result without diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @return a new successful result
     * @since 0.2.0
     */
    @NotNull
    @Override
    public <T> XiniResult<T> succeeded(@NotNull final T value) {
        return XiniResult.succeeded(value);
    }

    /**
     * Creates a failed result that keeps the exception.
     *
     * @param <T> value type
     * @param failure captured exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    @Override
    public <T> XiniResult<T> failed(@NotNull final XiniException failure) {
        return XiniResult.failed(failure);
    }
}
