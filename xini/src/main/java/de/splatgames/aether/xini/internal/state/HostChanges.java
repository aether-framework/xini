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
package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Holds the live changes a host gives to every configuration a loader makes.
 *
 * <p>The changes come from the published state of another configuration. They are part of the loaded state from its
 * start, as volatile changes: getters, listings and scripts see the changed values and none of the removed keys.
 *
 * @param values answers the changed values for the quantity types the loaded files declare, in load order; the order
 *               of its map is the order in which keys the files do not define are listed
 * @param removed distinct removed keys in path order
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record HostChanges(@NotNull Function<List<QuantityTypes>, Map<XiniPath, XiniValue>> values,
                          @NotNull @Unmodifiable List<XiniPath> removed) {

    /**
     * Copies the removed keys.
     *
     * @throws NullPointerException if an argument or a key is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HostChanges {
        Objects.requireNonNull(values, "values");
        removed = List.copyOf(Objects.requireNonNull(removed, "removed"));
    }

    /**
     * Builds the live layer of one load.
     *
     * @param evaluator evaluator of the load
     * @param key load identity
     * @param snapshot complete snapshot of the load
     * @return the layer that holds every change
     * @throws NullPointerException if an argument, a changed key or a changed value is {@code null}
     * @throws IllegalArgumentException if a change names the root, holds a script or names a removed key
     */
    @NotNull
    public LiveLayer layer(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey key,
                    @NotNull final XiniResolvedSnapshot snapshot) {
        final List<QuantityTypes> quantities = new ArrayList<>();
        for (final XiniDocument document : evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).documents()) {
            quantities.add(evaluator.get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(key, document.image().resource())));
        }
        return LiveLayer.of(this.values.apply(List.copyOf(quantities)), this.removed, snapshot);
    }

    /**
     * Describes the changes without a key or a value.
     *
     * @return the number of removed keys
     */
    @NotNull
    @Override
    public String toString() {
        return "HostChanges[removed=" + this.removed.size() + ']';
    }
}
