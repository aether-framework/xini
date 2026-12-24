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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Keeps the fixes of a request when one of them fails.
 *
 * <p>A fix that throws is left out, and the log gets a line with the class of the exception and the place in the code.
 * The same is written for its causes, because a query wraps what fails in it. The message of an exception can hold text
 * of the file, so it is not written. A fix that needs too much stack fails like any other. A request that is cancelled
 * ends as before, and so does one with another error.
 *
 * <h2>Thread safety</h2>
 * Not thread-safe; it belongs to one request.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FixGuard {

    /**
     * How the names of the packages begin whose code is named in the log.
     */
    private static final String OWN = "de.splatgames.aether.xini.";

    /**
     * Receives the lines.
     */
    @NotNull
    private final Consumer<String> log;

    /**
     * Largest number of causes that a line names.
     */
    private static final int MAX_CAUSES = 4;

    /**
     * Creates the guard of a request.
     *
     * @param log receives a line for each failure, also for one that it has already
     * @throws NullPointerException if {@code log} is {@code null}
     */
    FixGuard(@NotNull final Consumer<String> log) {
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Makes one fix.
     *
     * @param <T> the type of the fix
     * @param fix makes it
     * @return the fix, or {@code null} when there is none or when it failed
     * @throws NullPointerException if {@code fix} is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Nullable
    <T> T one(@NotNull final Supplier<@Nullable T> fix) {
        Objects.requireNonNull(fix, "fix");
        try {
            return fix.get();
        } catch (final CancelledException cancelled) {
            throw cancelled;
        } catch (final RuntimeException | StackOverflowError failure) {
            this.write(failure);
            return null;
        }
    }

    /**
     * Makes some fixes that belong together.
     *
     * @param <T> the type of a fix
     * @param fixes makes them
     * @return the fixes, or none when that failed
     * @throws NullPointerException if {@code fixes} is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    <T> List<T> all(@NotNull final Supplier<@Nullable List<T>> fixes) {
        final List<T> made = this.one(fixes);
        return made == null ? List.of() : made;
    }

    /**
     * Checks a fix.
     *
     * @param check the check
     * @return its result, or {@code false} when it failed
     * @throws NullPointerException if {@code check} is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    boolean holds(@NotNull final BooleanSupplier check) {
        Objects.requireNonNull(check, "check");
        return Boolean.TRUE.equals(this.one(check::getAsBoolean));
    }

    /**
     * Writes a failure and its causes to the log.
     *
     * @param failure the failure
     */
    private void write(@NotNull final Throwable failure) {
        final StringBuilder line = new StringBuilder("a quick fix failed and is left out: ").append(described(failure));
        Throwable cause = failure.getCause();
        for (int number = 0; number < MAX_CAUSES && cause != null; number++) {
            final StringBuilder _ = line.append(", caused by ").append(described(cause));
            cause = cause.getCause();
        }
        this.log.accept(line.toString());
    }

    /**
     * Describes a failure without its message.
     *
     * @param failure the failure
     * @return its class and the place in the code
     */
    @NotNull
    private static String described(@NotNull final Throwable failure) {
        String place = "an unknown place";
        for (final StackTraceElement frame : failure.getStackTrace()) {
            if (frame.getClassName().startsWith(OWN)) {
                place = frame.getFileName() + ":" + frame.getLineNumber();
                break;
            }
        }
        return failure.getClass().getName() + " at " + place;
    }
}
