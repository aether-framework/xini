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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The fixed catalog of host-function bodies that a case selects with the member {@code impl}.
 *
 * <p>A manifest cannot carry Java, so each granted host function names one body of this catalog. A function without
 * {@code impl} gets {@link #FAIL}: a case that calls it without saying what it does sees the host failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum HostImpl {

    /**
     * Answers the first argument, or {@code ()} without arguments.
     */
    ECHO,

    /**
     * Throws an {@link IllegalStateException} whose message holds the text of the arguments.
     */
    FAIL,

    /**
     * Answers {@code Err} with the first argument, or with the text {@code err} without arguments.
     */
    ERR,

    /**
     * Answers the number of the call as an {@code int}, starting at one for every policy.
     */
    COUNT,

    /**
     * Ignores the stop of its run: waits ten seconds whatever interrupts it, so the evaluator gives the run up as
     * unresponsive after its grace.
     */
    BLOCK;

    /**
     * Longest wait of {@link #BLOCK} in seconds.
     */
    private static final long BLOCK_SECONDS = 10L;

    /**
     * Returns the name a manifest writes for this body.
     *
     * @return lower-case name
     */
    @NotNull
    String spelling() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Finds the body a manifest names.
     *
     * @param spelling lower-case name
     * @return the body, or {@code null} when the catalog has none of that name
     */
    @Nullable
    static HostImpl find(@NotNull final String spelling) {
        for (final HostImpl impl : values()) {
            if (impl.spelling().equals(spelling)) {
                return impl;
            }
        }
        return null;
    }

    /**
     * Creates a new function of this body; a counting function starts at one.
     *
     * @return new thread-safe host function
     */
    @NotNull
    HostFunction create() {
        return switch (this) {
            case ECHO -> call -> call.argumentCount() == 0 ? HostResult.none() : HostResult.of(call.argument(0));
            case FAIL -> call -> {
                throw new IllegalStateException("host function " + call.functionName() + " failed: "
                        + arguments(call));
            };
            case ERR -> call -> HostResult.error(call.argumentCount() == 0 ? XiniValue.of("err") : call.argument(0));
            case COUNT -> {
                final AtomicInteger calls = new AtomicInteger();
                yield call -> HostResult.of(XiniValue.of(calls.incrementAndGet()));
            }
            case BLOCK -> call -> {
                final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(BLOCK_SECONDS);
                final CountDownLatch never = new CountDownLatch(1);
                boolean interrupted = false;
                for (long left = end - System.nanoTime(); left > 0L; left = end - System.nanoTime()) {
                    try {
                        never.await(left, TimeUnit.NANOSECONDS);
                    } catch (final InterruptedException exception) {
                        interrupted = true;
                    }
                }
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
                return HostResult.none();
            };
        };
    }

    /**
     * Writes the text of every argument of a call.
     *
     * @param call the call
     * @return the argument texts separated by commas
     */
    @NotNull
    private static String arguments(@NotNull final HostCall call) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < call.argumentCount(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            text.append(call.argument(index).text());
        }
        return text.toString();
    }
}
