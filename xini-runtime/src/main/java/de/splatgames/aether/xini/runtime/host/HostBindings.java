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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.nodes.runtime.capability.Capability;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds the host functions a policy registers, as the capability a script run reaches them through.
 *
 * <p>{@link ScriptPolicy#functions()} returns the registrations of a policy, and
 * {@link XiniCapabilities#forLoad(ScriptPolicy)} grants them to a run under the key {@code HostBindings}. A compiled
 * {@code host::name(..)} call looks its registration up by the declared name at the moment of the call, so one
 * compiled body runs under any policy that registers the function.
 *
 * <p>The type is an interface because the capability set of the runtime keys every grant by an interface; it is not
 * meant to be implemented outside XINI.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Their {@code toString()} names the number of functions only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptPolicy.Builder#function(HostSignature, HostFunction)
 */
@ApiStatus.NonExtendable
@ApiStatus.Experimental
public interface HostBindings extends Capability {

    /**
     * Bindings without any function.
     */
    @NotNull
    HostBindings EMPTY = RegisteredFunctions.EMPTY;

    /**
     * Finds the registration of a function.
     *
     * @param name the declared name, without {@code host::}; normalized as the signatures normalize it
     * @return the registration, or {@code null} when no function of that name is registered
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    Registration find(@NotNull final String name);

    /**
     * Returns the signatures of all registered functions, in the order of registration.
     *
     * @return the signatures; {@link HostSignatures#EMPTY} when nothing is registered
     */
    @NotNull
    HostSignatures signatures();

    /**
     * Pairs a declared signature with its implementation.
     *
     * @param signature the signature the file has to declare
     * @param function the implementation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Registration(@NotNull HostSignature signature, @NotNull HostFunction function) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if {@code signature} or {@code function} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Registration {
            Objects.requireNonNull(signature, "signature");
            Objects.requireNonNull(function, "function");
        }

        /**
         * Names the signature and never the implementation.
         *
         * @return {@code Registration[}, the signature and {@code ]}
         */
        @NotNull
        @Override
        public String toString() {
            return "Registration[" + this.signature + "]";
        }
    }
}
