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

package de.splatgames.aether.xini.runtime.host;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Implements a function that scripts call as {@code host::name(..)}.
 *
 * <p>A file declares the function with {@code extern fn name(params) -> T;} and the host registers an implementation
 * under the same name and signature with {@link ScriptPolicy.Builder#function}. The runtime converts the arguments to
 * model values, calls {@link #call(HostCall)} on the thread that runs the script, and checks the answer against the
 * declared result type before the value enters the script.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hostFunction :
 * final HostSignature signature = HostSignature.of(
 *         "scale", FunctionResultType.of(XiniType.LONG), XiniType.LONG);
 * final HostFunction scale = call -> HostResult.of(XiniValue.of(call.getLong(0) * 1_000L));
 * return ScriptPolicy.allow()
 *         .function(signature, scale)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The answer is a {@link HostResult}: {@link HostResult#of} for a value, {@link HostResult#none()} for a
 *   function without result, {@code Ok(())} or {@code None}, and {@link HostResult#error} for the {@code Err(e)} of a
 *   declared {@code Result<T, E>}. A returned value must have exactly the declared type.</li>
 *   <li>A thrown {@link RuntimeException}, an answer that does not fit the declared result, and a {@code null} answer
 *   end the script with the trap {@code XINI3018}. Its message names the function and a reason that XINI builds,
 *   such as the class of the exception; it never contains the exception's message or a value of the host. The
 *   exception is kept as the cause of the failure, and dropped when the calling function reads a {@code secret}
 *   key.</li>
 *   <li>An {@link Error} is no failure of the function; it ends the run as a failure of the runtime and is never
 *   remembered as the value of a key.</li>
 *   <li>{@code XINI3018} is remembered like any other result of a computed key. A function whose answer depends on
 *   anything other than its arguments, or that can fail for a passing reason, is declared {@code @volatile} in the
 *   file, so that its result is computed again.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe: one policy serves every load it is given to, and scripts of several files and
 * threads may call one function at the same time. A function runs under the deadline of the calling script and is
 * interrupted when the deadline passes; a function that blocks answers interrupts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostCall
 * @see HostResult
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
@ApiStatus.Experimental
public interface HostFunction {

    /**
     * Computes the outcome of one call.
     *
     * @param call the arguments of the call
     * @return a value, nothing, or an error value; never {@code null}
     */
    @NotNull
    HostResult call(@NotNull final HostCall call);
}
