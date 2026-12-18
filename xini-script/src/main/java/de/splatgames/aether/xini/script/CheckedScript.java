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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Holds the checked script of one key together with everything it reads by a static path.
 *
 * @param definition the definition that holds the script
 * @param type the type of the result: the declared type of the key, else the type of the body;
 *             {@link CheckType#ERROR} if a diagnostic explains why there is none
 * @param body the typed body
 * @param reads the resolved paths of the body
 * @param facts what is known about each key in {@code reads}, copied on construction
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptQueries#CHECKED_KEY
 */
@ApiStatus.Experimental
public record CheckedScript(@NotNull KeyDefinition definition, @NotNull CheckType type, @NotNull CheckedBody body,
                            @NotNull ReadSet reads,
                            @NotNull @Unmodifiable Map<ConfigurationTarget.Key, KeyFacts> facts) {

    /**
     * Validates the components and copies the map.
     *
     * @throws NullPointerException if a component, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key in {@code reads} has no facts
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CheckedScript {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(reads, "reads");
        facts = Map.copyOf(facts);
        for (final ReadSite site : reads.sites()) {
            if (site.target() instanceof final ConfigurationTarget.Key key && !facts.containsKey(key)) {
                throw new IllegalArgumentException("no facts for " + key);
            }
        }
    }

    /**
     * Lists the places that read a secret key or mention a secret function.
     *
     * <p>A section used as a value is not listed, because its keys are read when the script runs;
     * {@link ReadSet#hasDynamicReads()} tells about those.
     *
     * @return an immutable list in source order
     */
    @NotNull
    @Unmodifiable
    public List<ReadSite> secretReads() {
        return this.reads.sites().stream()
                .filter(site -> site.target() instanceof final ConfigurationTarget.Key key
                        && this.facts.get(key).secret())
                .toList();
    }
}
