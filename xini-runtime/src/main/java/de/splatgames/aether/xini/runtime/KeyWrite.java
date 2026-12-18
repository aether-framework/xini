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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Records one key that a mutating function call wrote, with the value it left there.
 *
 * <p>A completed {@link ScriptOutcome} carries its writes as data; the runtime applies none of them. The host commits
 * them, or discards them, after the call. The value is revealed: it carries no {@link XiniValue.Secret} wrapper, and
 * {@link #secret()} tells whether the written key is secret, so a host masks it wherever it shows the value.
 *
 * <p>The string form names the path only, never the value, whether the key is secret or not.
 *
 * @param path   written key, never the root
 * @param value  revealed value the call left in the key, or {@code null} when the call left an optional key absent
 * @param secret whether the written key is secret
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record KeyWrite(@NotNull XiniPath path, @Nullable XiniValue value, boolean secret) {

    /**
     * Validates one key write.
     *
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root, or {@code value} is secret or script source
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyWrite {
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("path must not be the root");
        }
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException("value must be revealed before recording a key write");
        }
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException("value must not be unevaluated script source");
        }
    }

    /**
     * Returns the written path without the value.
     *
     * @return {@code KeyWrite[path]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "KeyWrite[" + this.path + ']';
    }
}
