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
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Lets the {@code mut fn} of a run write the keys that the host grants.
 *
 * <p>{@link XiniCapabilities#forLoad(ScriptPolicy)} grants it under the key {@code KeyWrites} exactly when the policy
 * allows writes, through {@link ScriptPolicy.Builder#allowWrites()} or
 * {@link ScriptPolicy.Builder#allowWritesBelow(String)}. A call of a {@code mut fn} is refused before anything of it
 * runs when the run holds no such capability, or when a key that the function, or a {@code mut fn} it calls, can write
 * is not covered.
 *
 * <p>The type is an interface because the capability set of the runtime keys every grant by an interface; it is not
 * meant to be implemented outside XINI.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Their {@code toString()} never names a prefix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScriptPolicy.Builder#allowWrites()
 */
@ApiStatus.NonExtendable
@ApiStatus.Experimental
public interface KeyWrites extends Capability {

    /**
     * Reports whether a key may be written.
     *
     * <p>A prefix covers itself and every longer path by whole segments: {@code a} covers {@code a} and
     * {@code a.b}, but not {@code ab}.
     *
     * @param key path of the key
     * @return {@code true} if every key may be written or a granted prefix covers this one
     * @throws NullPointerException if {@code key} is {@code null}
     */
    boolean covers(@NotNull final XiniPath key);
}
