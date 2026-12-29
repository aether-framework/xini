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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * A fault of the host's own machinery that surfaced in a call, reported as {@code XINI5011}.
 *
 * <p>The exception is a plain {@link XiniException}: callers catch the base class and read the code. It never carries
 * the message of the fault that caused it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @deprecated internal to XINI and not meant for applications; catch {@link XiniException} and read its code
 *     instead. The class will be removed in 1.0, and the condition stays a {@link XiniException} with {@code XINI5011}
 */
@ApiStatus.Internal
@Deprecated(since = "0.2.0", forRemoval = true)
public final class XiniInternalException extends XiniException {

    /**
     * Serialization version for the initial exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param failure complete safe failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    XiniInternalException(@NotNull final Failure failure) {
        super(failure);
    }
}
