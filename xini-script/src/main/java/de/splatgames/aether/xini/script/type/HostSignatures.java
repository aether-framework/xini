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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Holds the explicitly registered host function signatures.
 *
 * <p>Registration order is retained and participates in equality. Lookup is constant-time by a case-sensitive NFC name;
 * the internal index is never used to produce ordered output. A name has exactly one signature and overloads are not
 * supported.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostSignature
 */
public final class HostSignatures {

    /**
     * Empty signature set.
     */
    @NotNull public static final HostSignatures EMPTY = new HostSignatures(List.of(), Map.of());

    /**
     * Registration-order signatures.
     */
    @NotNull private final @Unmodifiable List<HostSignature> signatures;
    /**
     * Exact-name lookup index.
     */
    @NotNull private final Map<String, HostSignature> byName;

    /**
     * Stores immutable ordered and indexed forms.
     * @param signatures registration-order list
     * @param byName lookup index
     */
    private HostSignatures(@NotNull final List<HostSignature> signatures,
                           @NotNull final Map<String, HostSignature> byName) {
        this.signatures = signatures;
        this.byName = byName;
    }

    /**
     * Copies a collection in iteration order and rejects duplicate names.
     * @param signatures signatures to register
     * @return {@link #EMPTY} for an empty collection, otherwise a new set
     * @throws NullPointerException if the collection or an element is {@code null}
     * @throws IllegalArgumentException if one name occurs twice
     */
    @NotNull
    public static HostSignatures of(@NotNull final Collection<HostSignature> signatures) {
        Objects.requireNonNull(signatures, "signatures");
        if (signatures.isEmpty()) {
            return EMPTY;
        }
        final List<HostSignature> ordered = new ArrayList<>(signatures.size());
        final Map<String, HostSignature> indexed = new HashMap<>();
        int index = 0;
        for (final HostSignature signature : signatures) {
            final HostSignature checked = Objects.requireNonNull(signature, "signatures[" + index + "]");
            if (indexed.putIfAbsent(checked.name(), checked) != null) {
                throw new IllegalArgumentException("host function " + checked.name() + " is registered twice");
            }
            ordered.add(checked);
            index++;
        }
        return new HostSignatures(List.copyOf(ordered), Map.copyOf(indexed));
    }

    /**
     * Finds a signature by the NFC form of a case-sensitive name.
     * @param name name to normalize and find
     * @return matching signature, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public HostSignature find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.byName.get(ScriptIdentifiers.normalize(name));
    }

    /**
     * Returns signatures in registration order.
     * @return immutable ordered list
     */
    @NotNull
    public @Unmodifiable List<HostSignature> all() {
        return this.signatures;
    }

    /**
     * Returns the registration count.
     *
     * @return non-negative size
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.signatures.size();
    }

    /**
     * Reports whether no signature is registered.
     *
     * @return whether the set is empty
     */
    public boolean isEmpty() {
        return this.signatures.isEmpty();
    }

    /**
     * Compares registration-order lists.
     * @param other value to compare
     * @return whether both inputs have equal ordered signatures
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof HostSignatures that && this.signatures.equals(that.signatures));
    }

    /**
     * Returns the ordered-list hash.
     *
     * @return hash
     */
    @Override
    public int hashCode() {
        return this.signatures.hashCode();
    }

    /**
     * Returns a bounded count summary.
     *
     * @return summary
     */
    @NotNull
    @Override
    public String toString() {
        return "HostSignatures[" + this.signatures.size() + "]";
    }
}
