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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * A {@code fn} or {@code mut fn} key of a configuration that the host can call.
 *
 * <p>A handle comes from {@link XiniSection#function(String)}. Arguments are converted like the values of
 * {@code set} and must be exactly representable in the parameter types; a wrong number or type is {@code XINI5006}
 * before anything runs, and {@code null} is accepted only for a parameter of an optional type. Calls are never
 * memoised. A call delivers a value, nothing, or an error:
 *
 * <ul>
 *   <li>a plain value or {@code Ok(v)} or {@code Some(v)} is delivered as the value;</li>
 *   <li>a unit result, {@code Ok(())} or {@code None} delivers nothing: {@link #call(Object...)} returns
 *       {@code null}, and {@link #call(Class, Object...)} is refused before anything runs;</li>
 *   <li>{@code Err(e)}, a trap, a limit and a failed check are failures: both call forms throw
 *       {@link XiniScriptFailedException}, and {@link #tryCall(Object...)} returns them.</li>
 * </ul>
 *
 * <p>A Java record passed for a struct parameter is written by its record codec, as {@code set} writes a record, and
 * each component fills the struct field of its name; a {@link XiniValue.Struct} of the declared type is passed as it
 * is.
 *
 * <p>A secret function delivers its real value through {@link #call(Class, Object...)} only; the other forms deliver
 * a {@link XiniValue.Secret}, and its error value is masked in every form.
 *
 * <p>A {@code mut fn} of a live configuration runs as one change of it. The call waits for the configuration's
 * writer lock no longer than its script deadline ({@code XINI3015}; an interrupt while it waits is {@code XINI3016}
 * and keeps the thread's interrupt flag), runs, and publishes its writes as one change of cause
 * {@link de.splatgames.aether.xini.event.XiniChange.Cause#SCRIPT}, named by {@link XiniCallResult#writtenPaths()}.
 * A call that fails publishes nothing, nor does one whose write the files refuse ({@code XINI3021}, kind
 * {@link de.splatgames.aether.xini.runtime.ScriptFailure.Kind#WRITE_REFUSED}) or whose writes break a check
 * ({@code XINI3022}, kind {@link de.splatgames.aether.xini.runtime.ScriptFailure.Kind#CHECK_FAILED}). A volatile key
 * changes in memory; any other key becomes an unsaved change that the next save writes. A host that did not grant
 * the keys the function may write gets {@code XINI5009} before anything runs, and so does every call through a
 * snapshot. Inside {@link XiniConfig#edit} a {@code mut fn} is called through the transaction's handle,
 * {@link de.splatgames.aether.xini.edit.XiniTransaction#function(String)}, and joins the edit; a handle of the
 * configuration called there is refused with {@link IllegalStateException}, and so is a change, a save or a reload of
 * the configuration that a function of the host makes on the thread that runs the call: nothing commits while the
 * call runs. A function of the host that
 * changes the configuration on another thread waits until the call ended, and the call ends by its deadline. A waiter
 * that sees one call run for a quarter of that deadline gives up with {@link IllegalStateException}; the time an edit
 * holds the lock between its calls does not count.
 *
 * <p>While a call of a transaction's handle runs, a function of the host can neither change the transaction,
 * {@code rollback()} included, nor call through it, and no function can be called from inside an evaluation of its
 * own configuration on the thread of that evaluation; both are {@link IllegalStateException} to the host function,
 * which fails the call with {@code XINI3018} if it lets the exception escape.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptHostWrite :
 * final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
 * final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
 *         "#xini 1\n#scripts allow\n[pool]\nvolatile size: int = 8\nmax: int = 64\n"
 *                 + "mut fn resize(n: int) -> int {\n  let old = self.size;\n  self.size = n;\n  old\n}\n"
 *                 + "check bounds = self.size <= self.max\n"));
 * final XiniFunction resize = config.function("pool.resize");
 * final int old = resize.call(Integer.class, 32);
 * final XiniCallResult tooBig = resize.tryCall(99);
 * return List.of(old, config.getInt("pool.size"), tooBig.diagnostics().getFirst().code());
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptHostCall :
 * final ScriptPolicy policy = ScriptPolicy.allow()
 *         .function(HostSignature.of("baseDelay", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
 *                 call -> HostResult.of(XiniValue.of(
 *                         100L * ((XiniValue.Int) call.argument(0)).value().longValueExact())))
 *         .build();
 * final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
 *         "#xini 1\n#scripts allow\nscript {\n  extern fn baseDelay(attempt: long) -> long;\n}\n"
 *                 + "[retry]\nfn timeout(attempt: long) -> long = host::baseDelay(attempt) + 50\n"));
 * final XiniFunction timeout = config.function("retry.timeout");
 * final long millis = timeout.call(Long.class, 3L);
 * final XiniCallResult refused = timeout.tryCall("five");
 * return List.of(millis, refused.hasErrors(), refused.diagnostics().getFirst().code());
 * }
 * <!-- @formatter:on -->
 *
 * <p>A handle fixes the parameter and result types when it is made. A call through a handle whose function now has
 * another signature is refused with {@code XINI5013}; {@link #isCurrent()} tells it beforehand and {@link #renew()}
 * makes a current handle. A changed body keeps the handle current: the body is looked up at each call.
 *
 * <h2>Thread safety</h2>
 * A handle of a configuration or of a snapshot is thread-safe: the former calls the state current at each call, the
 * latter the snapshot's state. A handle of a transaction is confined to the thread and the lifetime of the edit
 * callback, like the transaction: every method that reads the function, {@link #isCurrent()} and {@link #renew()}
 * included, throws {@link IllegalStateException} on another thread or after the callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface XiniFunction {

    /**
     * Returns the path of the function.
     *
     * @return the absolute path
     */
    @NotNull
    XiniPath path();

    /**
     * Returns the parameter types in order.
     *
     * @return the immutable parameter types, as the function was declared when the handle was made
     */
    @NotNull
    @Unmodifiable
    List<XiniType> parameterTypes();

    /**
     * Returns the result type: a key type, unit, or a {@code Result<T, E>} whose {@code E} is a key type and whose
     * {@code T} is a key type or unit.
     *
     * @return the result type, as the function was declared when the handle was made
     */
    @NotNull
    FunctionResultType resultType();

    /**
     * Tells whether the function is a {@code mut fn}, which may write keys.
     *
     * @return {@code true} for a {@code mut fn}
     */
    boolean isWriting();

    /**
     * Calls a function whose result type promises a value and converts that value to a supported class.
     *
     * @param <T> type of the value
     * @param resultType class of the value, one the typed getters support
     * @param arguments arguments in parameter order
     * @return the value, the real one for a secret function
     * @throws NullPointerException if {@code resultType} or the argument array is {@code null}
     * @throws XiniTypeException {@code XINI5001} when the result type promises no value, {@code XINI5006} for
     *                           arguments that do not fit, {@code XINI5005} when the key is no longer a function,
     *                           {@code XINI5013} when the function has another signature than the handle
     * @throws XiniScriptDeniedException {@code XINI5004} when the file no longer runs scripts
     * @throws XiniScriptDeniedException {@code XINI5009} for a writing function that may not write
     * @throws XiniScriptFailedException for a returned {@code Err}, a trap, a limit, a failed check, a refused write
     *                                    or a writer lock not taken in time
     * @throws IllegalStateException if a writing function is called inside {@link XiniConfig#edit} through a handle
     *                               of the configuration rather than of the transaction, by a function of the host that
     *                               calls while its own thread evaluates the configuration, or for a handle of a
     *                               transaction outside its thread or callback
     */
    @NotNull
    @Blocking
    <T> T call(@NotNull final Class<T> resultType, @NotNull final Object... arguments);

    /**
     * Calls the function and returns the value it delivers as XINI sees it.
     *
     * @param arguments arguments in parameter order
     * @return the value, a {@link XiniValue.Secret} for a secret function, or {@code null} when the call delivers none
     * @throws NullPointerException if the argument array is {@code null}
     * @throws XiniTypeException {@code XINI5006} for arguments that do not fit, {@code XINI5005} when the key is no
     *                           longer a function, {@code XINI5013} when the function has another signature than the
     *                           handle
     * @throws XiniScriptDeniedException {@code XINI5004} when the file no longer runs scripts
     * @throws XiniScriptDeniedException {@code XINI5009} for a writing function that may not write
     * @throws XiniScriptFailedException for a returned {@code Err}, a trap, a limit, a failed check, a refused write
     *                                    or a writer lock not taken in time
     * @throws IllegalStateException if a writing function is called inside {@link XiniConfig#edit} through a handle
     *                               of the configuration rather than of the transaction, by a function of the host that
     *                               calls while its own thread evaluates the configuration, or for a handle of a
     *                               transaction outside its thread or callback
     */
    @Nullable
    @Blocking
    XiniValue call(@NotNull final Object... arguments);

    /**
     * Calls the function and returns the outcome - a value, nothing, or an error - instead of throwing.
     *
     * @param arguments arguments in parameter order
     * @return the outcome; every refusal and failure {@link #call(Object...)} would throw is a result with errors
     * @throws NullPointerException if the argument array is {@code null}
     * @throws IllegalStateException if a writing function is called inside {@link XiniConfig#edit} through a handle
     *                               of the configuration rather than of the transaction, by a function of the host that
     *                               calls while its own thread evaluates the configuration, or for a handle of a
     *                               transaction outside its thread or callback
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    XiniCallResult tryCall(@NotNull final Object... arguments);

    /**
     * Tells whether the function at the path still has the signature of this handle.
     *
     * <p>The signature is the parameter types, the result type and whether the function writes or is secret. A
     * changed body or a renamed parameter keeps the handle current; a handle that is not current refuses every call
     * with {@code XINI5013} until it is replaced by {@link #renew()}. The answer holds for the state current when it
     * is given; a change of the configuration can make it stale at once.
     *
     * @return {@code false} when the key is gone, no longer a function, its file no longer runs scripts, or the
     *         function has another signature
     * @throws IllegalStateException for a handle of a transaction used on another thread or after the callback
     * @throws UnsupportedOperationException by the default body only, which no handle of XINI uses; it exists so that
     *                                       adding the method breaks no compiled code
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    default boolean isCurrent() {
        throw new UnsupportedOperationException("isCurrent");
    }

    /**
     * Returns a handle for the function now at the path of this one, with its current signature.
     *
     * <p>The new handle belongs to the same view as this one: a handle of a transaction renews into the same
     * transaction.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=scriptHostRenew :
     * final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini",
     *         "#xini 1\n#scripts allow\n[retry]\nfn delay(attempt: long) -> long = attempt * 100\n"));
     * final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).build()
     *         .load(XiniSource.memory(files, "app.xini"));
     * final XiniFunction delay = config.function("retry.delay");
     * files.put("app.xini", "#xini 1\n#scripts allow\n[retry]\n"
     *         + "fn delay(attempt: long, base: long) -> long = attempt * base\n");
     * config.reload();
     * final String refused = delay.tryCall(3L).diagnostics().getFirst().code();
     * final XiniFunction current = delay.isCurrent() ? delay : delay.renew();
     * return List.of(refused, current.call(Long.class, 3L, 50L));
     * }
     * <!-- @formatter:on -->
     *
     * @return a new handle with the current signature
     * @throws de.splatgames.aether.xini.exception.XiniMissingKeyException if nothing is defined at the path
     *                                                                     ({@code XINI5000})
     * @throws XiniTypeException {@code XINI5005} if the path defines no function, {@code XINI5006} if its new
     *                           signature cannot cross to Java
     * @throws XiniScriptDeniedException {@code XINI5004} if the defining file no longer runs its scripts
     * @throws IllegalStateException for a handle of a transaction used on another thread or after the callback
     * @throws UnsupportedOperationException by the default body only, which no handle of XINI uses; it exists so that
     *                                       adding the method breaks no compiled code
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Experimental
    default XiniFunction renew() {
        throw new UnsupportedOperationException("renew");
    }
}
