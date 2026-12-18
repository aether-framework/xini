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

package de.splatgames.aether.xini.bind;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Signals that a codec cannot decode the supplied configuration node.
 *
 * <p>The reason is reported as {@code XINI5055} by binding. When the node is secret-tainted, binding withholds the
 * reason
 * and does not attach the exception as a cause. Instances are otherwise ordinary unchecked exceptions and are safe for
 * use by application codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodec#decode(XiniNode)
 */
public final class XiniDecodeException extends RuntimeException {

    /**
     * Serialization version for the initial exception form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stable reason retained independently of inherited exception state.
     */
    @NotNull
    private final String reason;

    /**
     * Creates a decoding failure without a cause.
     *
     * @param reason value-free explanation of the rejection
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public XiniDecodeException(@NotNull final String reason) {
        this(reason, null);
    }

    /**
     * Creates a decoding failure with its application cause.
     *
     * @param reason value-free explanation of the rejection
     * @param cause underlying failure, or {@code null}
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public XiniDecodeException(@NotNull final String reason, @Nullable final Throwable cause) {
        super(Objects.requireNonNull(reason, "reason"), cause);
        this.reason = reason;
    }

    /**
     * Returns the codec-supplied explanation.
     *
     * @return non-null reason text
     */
    @NotNull
    public String reason() {
        return this.reason;
    }
}
