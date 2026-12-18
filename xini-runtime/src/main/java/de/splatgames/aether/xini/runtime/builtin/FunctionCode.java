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
package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Code of an argument that is a function, as {@link BuiltinCall#asFunction(int)} compiles it.
 *
 * <p>A built-in function runs it once per call, in the order of its arguments, and calls the function it yields as
 * often as it needs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GuestFunction
 */
@ApiStatus.Experimental
@FunctionalInterface
public interface FunctionCode {

    /**
     * Evaluates the argument.
     *
     * @param frame activation frame the call of the built-in function runs in
     * @param context active execution context
     * @return the function, to be called during this call of the built-in function only
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the evaluation of the argument fails
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    @NotNull
    GuestFunction execute(@NotNull final Frame frame, @NotNull final ExecutionContext context);
}
