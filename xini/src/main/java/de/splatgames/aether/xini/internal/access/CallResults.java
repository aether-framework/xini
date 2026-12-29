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

package de.splatgames.aether.xini.internal.access;

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the implementation access to the creation of call results, which the public API does not show.
 *
 * <p>The package {@code call} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniCallResult} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class CallResults {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private CallResults() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniCallResult} is accepted, and only once. XiniCallResult
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep XiniCallResult from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(XiniCallResult.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniCallResult registers this access");
        }
        if (CallResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        CallResults.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     * @throws IllegalStateException if the public type has registered no implementation, which happens only while
     *         its own initialization is still running on this thread
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = CallResults.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniCallResult.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = CallResults.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniCallResult registered no access; it is still initializing");
        }
        return initialized;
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
    public static XiniCallResult completed(@Nullable final XiniValue value, @NotNull final ScriptStats stats,
            @NotNull final List<XiniPath> writtenPaths) {
        return calls().completed(value, stats, writtenPaths);
    }

    /**
     * Creates the result of a call that failed or was refused.
     *
     * @param thrown the exception the throwing form raises
     * @param stats work the run used
     * @return the result
     */
    @NotNull
    public static XiniCallResult failed(@NotNull final XiniException thrown, @NotNull final ScriptStats stats) {
        return calls().failed(thrown, stats);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {

        /**
         * Creates the result of a call that completed.
         *
         * @param value delivered value, or {@code null} for none
         * @param stats work the run used
         * @param writtenPaths keys the call wrote
         * @return the result
         */
        @NotNull
        XiniCallResult completed(@Nullable final XiniValue value, @NotNull final ScriptStats stats,
                @NotNull final List<XiniPath> writtenPaths);

        /**
         * Creates the result of a call that failed or was refused.
         *
         * @param thrown the exception the throwing form raises
         * @param stats work the run used
         * @return the result
         */
        @NotNull
        XiniCallResult failed(@NotNull final XiniException thrown, @NotNull final ScriptStats stats);
    }
}
