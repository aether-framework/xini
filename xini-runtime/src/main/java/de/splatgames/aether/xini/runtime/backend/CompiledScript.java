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

package de.splatgames.aether.xini.runtime.backend;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Executes one checked computed-value body.
 *
 * <p>{@link #evaluate(ExecutionContext, ScriptEnvironment)} runs the body exactly once, charging the execution context
 * before every unit of work. It returns {@code null} only for {@code None} of an optional type. A non-null result is
 * the revealed value and is never a {@link XiniValue.Secret} or {@link XiniValue.Script} wrapper.
 *
 * <p>Value traps propagate as {@link de.splatgames.aether.xini.runtime.diagnostic.XiniTrap}; framework evaluation
 * aborts propagate unchanged and are never caught here. Implementations are immutable and may be evaluated
 * concurrently by independent top-level runs. One instance does not retain a run environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface CompiledScript {

    /**
     * Runs the checked script body once in an active evaluation.
     *
     * @param context active framework execution context
     * @param environment authority-scoped configuration environment
     * @return a revealed result, or {@code null} for an absent optional result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if guest evaluation raises a value trap
     */
    @Nullable
    XiniValue evaluate(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment);

    /**
     * Reports whether the source script is declared secret.
     *
     * @return the static secrecy property
     */
    boolean isSecret();

    /**
     * Reports whether the body statically uses clock, random or a volatile external function.
     *
     * @return the static volatility property
     */
    boolean isVolatile();
}
