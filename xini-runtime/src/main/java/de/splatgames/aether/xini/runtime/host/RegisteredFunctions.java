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

import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements {@link HostBindings} over registrations collected by a policy builder.
 *
 * <p>The signatures are indexed by {@link HostSignatures}, which also normalizes the name of a look-up; the
 * implementations are indexed by the normalized name the signature carries. Both indexes are built once, so a look-up
 * during a run costs two hash probes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RegisteredFunctions implements HostBindings {

    /**
     * Bindings without any function.
     */
    @NotNull
    static final RegisteredFunctions EMPTY = new RegisteredFunctions(HostSignatures.EMPTY, Map.of());

    /**
     * Signatures of the registered functions in registration order.
     */
    @NotNull
    private final HostSignatures signatures;

    /**
     * Registrations by normalized function name.
     */
    @NotNull
    private final Map<String, Registration> byName;

    /**
     * Stores the two indexes.
     *
     * @param signatures signatures in registration order
     * @param byName registrations by normalized name
     */
    private RegisteredFunctions(@NotNull final HostSignatures signatures,
                                @NotNull final Map<String, Registration> byName) {
        this.signatures = signatures;
        this.byName = byName;
    }

    /**
     * Builds bindings from registrations whose names are already known to be distinct.
     *
     * @param registrations registrations in registration order
     * @return {@link #EMPTY} for no registrations, otherwise new bindings
     */
    @NotNull
    static RegisteredFunctions of(@NotNull final Collection<Registration> registrations) {
        if (registrations.isEmpty()) {
            return EMPTY;
        }
        final List<HostSignature> ordered = new ArrayList<>(registrations.size());
        final Map<String, Registration> indexed = new HashMap<>();
        for (final Registration registration : registrations) {
            ordered.add(registration.signature());
            indexed.put(registration.signature().name(), registration);
        }
        return new RegisteredFunctions(HostSignatures.of(ordered), Map.copyOf(indexed));
    }

    /**
     * Finds a registration through the signature index, which normalizes the name.
     *
     * @param name the declared name
     * @return the registration, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Override
    public Registration find(@NotNull final String name) {
        final HostSignature signature = this.signatures.find(Objects.requireNonNull(name, "name"));
        return signature == null ? null : this.byName.get(signature.name());
    }

    /**
     * Returns the signatures in registration order.
     *
     * @return the signatures
     */
    @NotNull
    @Override
    public HostSignatures signatures() {
        return this.signatures;
    }

    /**
     * Names the number of functions only.
     *
     * @return {@code HostBindings[<n> functions]}
     */
    @NotNull
    @Override
    public String toString() {
        return "HostBindings[" + this.signatures.size() + " functions]";
    }
}
