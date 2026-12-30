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

import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports diagnostics that prevented a configuration from being published.
 *
 * <p>Unreadable, oversized or undecodable roots and configuration errors all use this exception. No partial snapshot is
 * exposed. Every rendering follows the load's redaction plan and never includes the value of a secret key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniLoadException extends XiniException {

    /**
     * Serialization version for the initial exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates one load exception from a safe failure.
     *
     * @param failure complete load failure
     * @return a new load exception
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static XiniLoadException of(@NotNull final Failure failure) {
        return new XiniLoadException(Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Stores one complete load failure.
     *
     * @param failure complete safe failure
     */
    private XiniLoadException(@NotNull final Failure failure) {
        super(failure);
    }

    /**
     * Copies one load exception into a distinct instance.
     *
     * @param source immutable source exception
     */
    private XiniLoadException(@NotNull final XiniLoadException source) {
        super(source);
    }

    /**
     * Returns this failure as a non-throwing load result.
     *
     * @return a new failed result on every call
     */
    @NotNull
    public XiniLoadResult result() {
        return LoadResults.failed(this);
    }

    /**
     * Creates a distinct exception with the same immutable failure state.
     *
     * @return a new load exception
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public XiniLoadException copy() {
        return this.duplicate();
    }

    /**
     * Creates a distinct exception with the same immutable failure state, for the bridge of the implementation.
     *
     * @return a new load exception
     * @since 0.2.0
     */
    @NotNull
    XiniLoadException duplicate() {
        return new XiniLoadException(this);
    }
}
