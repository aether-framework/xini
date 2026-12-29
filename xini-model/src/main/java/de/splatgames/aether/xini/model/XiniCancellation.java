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
 * blocks on the token. A token is asked from the thread that runs the operation, so its answer must be cheap and safe
 * to read from any thread; a {@link java.util.concurrent.atomic.AtomicBoolean} read through a method reference is the
 * usual form. Once a token answered {@code true} it should keep answering so.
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
     * @return {@code true} once the host wants the operation to stop
     */
    boolean isCancelled();
}
