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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * The compiled initializer of one constant.
 *
 * <p>Evaluating it gives the constant's value in the form compiled code holds it, which
 * {@link CompileSource#constantCarrier} hands back to the backend for every body that names the constant. That form
 * exists for every type, a tuple included, so no conversion to a configuration value and no key type is needed.
 * Evaluation charges what the initializer does, as a body does.
 *
 * <p>A compiled constant is immutable and may be evaluated on many threads at once, each with its own execution
 * context and environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class CompiledConstant {

    /**
     * Compiled code of the initializer.
     */
    @NotNull
    private final Unit unit;

    /**
     * Creates a compiled constant.
     *
     * @param unit compiled code of the initializer
     */
    CompiledConstant(@NotNull final Unit unit) {
        this.unit = unit;
    }

    /**
     * Evaluates the initializer in a fresh frame.
     *
     * @param context active execution context
     * @param environment operations the host offers
     * @return the value as compiled code holds it; the unit value for an initializer of the type {@code ()}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if an operation of the initializer fails
     * @throws de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded if the active levels of the
     *         evaluation would exceed {@link ClosureBackend#MAX_ACTIVE_LEVELS}
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    @NotNull
    public Object evaluate(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(environment, "environment");
        final Run run = new Run(environment);
        final int levels = this.unit.height() + ClosureBackend.EVALUATION_LEVELS;
        run.enter(levels, context);
        final Frame frame;
        try {
            frame = this.unit.open(run);
            this.unit.execute(frame, context);
        } finally {
            run.leave(levels);
        }
        final Carrier carrier = this.unit.carrier();
        return carrier == null ? XiniVariant.unit() : carrier.returned(frame);
    }

    /**
     * Describes the constant without its text, literals or value.
     *
     * @return the type name
     */
    @NotNull
    @Override
    public String toString() {
        return "CompiledConstant[closure]";
    }
}
