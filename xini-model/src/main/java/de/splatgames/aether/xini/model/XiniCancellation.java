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

package de.splatgames.aether.xini.model;

import org.jetbrains.annotations.NotNull;

/**
 * Answers whether the host wants a running operation of XINI to stop.
 *
 * <p>A host passes a token to an operation that may take long, such as a load, a reload or a save. The operation asks
 * the token at points where it can stop cleanly and gives up as soon as the token answers {@code true}; it never
 * blocks on the token. Once a token answered {@code true} it should keep answering so.
 *
 * <h2>What an implementation must keep</h2>
 * <ul>
 *   <li><b>It is asked often.</b> One operation asks many times, in its inner loops, so the answer must be fast: read a
 *       flag, take no lock, wait for nothing and do no input or output.</li>
 *   <li><b>It is asked from any thread.</b> Usually that is the thread that runs the operation, but it can be another
 *       one, and several at once, while the host sets the flag from a thread of its own. The answer must therefore be
 *       safe to read without further synchronization; a {@link java.util.concurrent.atomic.AtomicBoolean} read through
 *       a method reference is the usual form.</li>
 *   <li><b>It must not throw.</b> A token that throws all the same does not cancel the operation: the operation ends,
 *       publishes nothing half-done, and the exception or error reaches the caller of the operation as the very object
 *       the token threw. XINI neither wraps it nor reports it as a diagnostic, and adds nothing of the file to it.</li>
 * </ul>
 *
 * <p>The interface carries no type of another library, so a host can store, pass and implement it with no dependency
 * other than XINI itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@FunctionalInterface
public interface XiniCancellation {

    /**
     * Token that never asks an operation to stop.
     */
    @NotNull
    XiniCancellation NONE = () -> false;

    /**
     * Reports whether the operation that holds this token should stop.
     *
     * <p>The method is asked often and possibly from several threads; it must answer fast and must not throw.
     *
     * @return {@code true} once the host wants the operation to stop
     */
    boolean isCancelled();
}
