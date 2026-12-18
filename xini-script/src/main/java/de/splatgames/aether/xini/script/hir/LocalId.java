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

package de.splatgames.aether.xini.script.hir;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one local variable or parameter of a checked body.
 *
 * <p>Indexes are allocated in source order within one body: the parameters of a function take {@code 0} to
 * {@code n - 1} in declaration order, then every {@code let} binding takes the next index. An index is unique in its
 * body and is never reused after the scope of its binding ends, so two shadowing bindings have two identities. The
 * wildcard {@code _} is never a local.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param index position in allocation order within one body
 * @param name NFC source name of the binding
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record LocalId(@Range(from = 0, to = Integer.MAX_VALUE) int index, @NotNull String name) {

    /**
     * Validates the identity.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative or {@code name} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LocalId {
        Objects.requireNonNull(name, "name");
        if (index < 0) {
            throw new IllegalArgumentException("a local index must not be negative: " + index);
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a local name must not be empty");
        }
    }
}
