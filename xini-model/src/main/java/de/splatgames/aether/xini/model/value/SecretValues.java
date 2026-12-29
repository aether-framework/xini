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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Gives the library's own modules the payload of a {@link XiniValue.Secret}.
 *
 * <p>A secret has no public method that returns its payload, and the public conversion methods of
 * {@link XiniConversion} refuse one. An application reaches the clear value only through the typed getters, binding, a
 * codec's {@code XiniNode.revealedValue()}, the typed call of a secret function, the arguments of a host function it
 * granted to scripts, the saved file, the document, an export that reveals secrets and the isolation wire. Those paths
 * live in other modules than the value, and a module may not import another module's {@code internal} package; this
 * type is the one seam between them. It is public because the class path offers nothing narrower and is not named by
 * any public signature of the library.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * <p>Nothing checks the caller. Class-path code can always reach internals, by this type or by reflection with
 * {@code setAccessible}, so the rule is API hygiene and not a sandbox against host Java code.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class SecretValues {

    /**
     * Prevents construction of the utility class.
     */
    private SecretValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the payload of a secret.
     *
     * @param secret the masked value
     * @return the non-secret payload
     * @throws NullPointerException if {@code secret} is {@code null}
     */
    @NotNull
    public static XiniValue reveal(@NotNull final XiniValue.Secret secret) {
        Objects.requireNonNull(secret, "secret");
        return secret.reveal();
    }

    /**
     * Returns the payload of a secret, or any other value unchanged.
     *
     * <p>A {@code null} value, which stands for a key without a value, is returned unchanged as well.
     *
     * @param value the value, masked or not, or {@code null}
     * @return the payload of a secret, otherwise {@code value}
     */
    @Nullable
    @Contract("null -> null; !null -> !null")
    public static XiniValue unmask(@Nullable final XiniValue value) {
        return value instanceof final XiniValue.Secret secret ? secret.reveal() : value;
    }

    /**
     * Converts a value for the typed access of the library, a secret included.
     *
     * <p>The outcome of a secret holds its clear carrier; a failure holds the masked value.
     *
     * @param value the stored value, masked or not
     * @param requested the requested type; optionality is ignored
     * @return the converted Java carrier or the first conversion failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniConversion.Outcome convert(@NotNull final XiniValue value, @NotNull final XiniType requested) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(requested, "requested");
        return XiniConversion.internal(value, requested, false);
    }

    /**
     * Converts a value with the lenient grammar for the typed access of the library, a secret included.
     *
     * @param value the stored value, masked or not
     * @param requested the requested type; optionality is ignored
     * @return the converted Java carrier or the first conversion failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static XiniConversion.Outcome convertLenient(@NotNull final XiniValue value,
                                                        @NotNull final XiniType requested) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(requested, "requested");
        return XiniConversion.internal(value, requested, true);
    }
}
