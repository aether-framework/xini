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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Failure;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;

/**
 * Reports one or more failures while binding a record, mapper, codec or schema.
 *
 * <p>{@link #diagnostics()} contains every retained problem from the operation. {@link #target()} identifies a record
 * target when one exists and is {@code null} for mapper or schema validation. A cause is attached only when its message
 * cannot carry a secret value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniBindException extends XiniException {

    /**
     * Serialization version for the initial exception form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Requested record class, or {@code null} for a non-record operation.
     */
    @Nullable
    private final Class<?> target;

    /**
     * Creates one exception from a complete failure.
     *
     * @param failure complete safe failure
     * @param target requested record class, or {@code null}
     */
    private XiniBindException(@NotNull final Failure failure, @Nullable final Class<?> target) {
        super(failure);
        this.target = target;
    }

    /**
     * Creates one binding exception for package peers.
     *
     * @param failure complete safe failure
     * @param target requested record class, or {@code null}
     * @return new binding exception
     */
    @NotNull
    static XiniBindException of(@NotNull final Failure failure, @Nullable final Class<?> target) {
        return new XiniBindException(failure, target);
    }

    /**
     * Returns the requested record target when the operation had one.
     *
     * @return record class, or {@code null} for mapper and schema operations
     */
    @Nullable
    public Class<?> target() {
        return this.target;
    }
}
