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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Answers which keys a run may write, from the static grants of the same policy.
 *
 * <p>The grants that a load is checked against decide the coverage, so a {@code mut fn} that loads without a warning
 * runs, and one that is warned about is refused.
 *
 * @param grants the static grants of the policy, with at least one write grant
 * @author Erik Pförtner
 * @since 0.1.0
 */
record WriteGrant(@NotNull HostGrants grants) implements KeyWrites {

    /**
     * Rejects grants without a write.
     *
     * @throws NullPointerException if {@code grants} is {@code null}
     * @throws IllegalArgumentException if the grants allow no write
     */
    @SuppressWarnings("RequireJavadocComplete")
    WriteGrant {
        if (!Objects.requireNonNull(grants, "grants").grantsAnyWrite()) {
            throw new IllegalArgumentException("a write grant needs a write");
        }
    }

    /**
     * Reports whether the grants cover a key.
     *
     * @param key path of the key
     * @return {@code true} if every key may be written or a granted prefix covers this one
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Override
    public boolean covers(@NotNull final XiniPath key) {
        return this.grants.grantsWrite(Objects.requireNonNull(key, "key"));
    }

    /**
     * Names the kind of the grant, never a prefix.
     *
     * @return {@code KeyWrites[all]} or {@code KeyWrites[prefixes]}
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyWrites[" + (this.grants.grantsWrite(XiniPath.root()) ? "all" : "prefixes") + "]";
    }
}
