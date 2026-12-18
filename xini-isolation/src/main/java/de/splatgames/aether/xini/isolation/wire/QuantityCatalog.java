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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves file-scoped quantity-type tags carried by the isolation wire protocol.
 *
 * <p>Files remain in load order. A lookup first selects the exact declaring resource and then applies the indexed
 * file's normalized-name lookup. Poisoned first declarations remain poisoned and therefore resolve to {@code null}.
 * Structural
 * quantity types shared by several files are associated with the first matching file in load order.
 *
 * <h2>Performance</h2>
 * Construction is linear in files and declarations. File lookup and reverse type lookup are constant-time; finding a
 * declaration within a selected file has the normalization cost documented by {@link QuantityTypes#find(String)}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Incoming lists are copied and all returned collections are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WireValue
 */
public final class QuantityCatalog {

    /**
     * Shared empty catalog.
     */
    @NotNull
    private static final QuantityCatalog EMPTY = new QuantityCatalog(List.of(), Map.of(), Map.of(), 0);

    /**
     * File indexes in load order.
     */
    @NotNull
    private final List<QuantityTypes> indexes;

    /**
     * File indexes by exact resource identity.
     */
    @NotNull
    private final Map<ResourceId, QuantityTypes> byFile;

    /**
     * First declaring file by complete structural quantity type.
     */
    @NotNull
    private final Map<XiniType, ResourceId> filesByType;

    /**
     * Number of complete declarations represented by the catalog.
     */
    private final int typeCount;

    /**
     * Stores immutable validated lookup state.
     *
     * @param indexes file indexes in load order
     * @param byFile indexes by resource
     * @param filesByType first resource by quantity type
     * @param typeCount complete declaration count
     */
    private QuantityCatalog(@NotNull final List<QuantityTypes> indexes,
                            @NotNull final Map<ResourceId, QuantityTypes> byFile,
                            @NotNull final Map<XiniType, ResourceId> filesByType,
                            final int typeCount) {
        this.indexes = indexes;
        this.byFile = byFile;
        this.filesByType = filesByType;
        this.typeCount = typeCount;
    }

    /**
     * Returns the shared empty catalog.
     *
     * @return a catalog containing no file or quantity type
     */
    @NotNull
    @Contract(pure = true)
    public static QuantityCatalog empty() {
        return EMPTY;
    }

    /**
     * Builds a catalog from file indexes in load order.
     *
     * <p>At most {@link XiniWire#MAX_FILES} files are accepted. Two indexes for the same resource are ambiguous and are
     * rejected before the catalog is published.
     *
     * @param files file indexes in load order
     * @return a new immutable catalog, or the shared empty catalog for an empty list
     * @throws NullPointerException if {@code files} or an element is {@code null}
     * @throws IllegalArgumentException if there are too many files or a resource occurs more than once
     */
    @NotNull
    @Contract(value = "null -> fail", pure = true)
    public static QuantityCatalog of(@NotNull final List<QuantityTypes> files) {
        Objects.requireNonNull(files, "files");
        if (files.size() > XiniWire.MAX_FILES) {
            throw new IllegalArgumentException("a quantity catalog has more than 65536 files");
        }
        if (files.isEmpty()) {
            return EMPTY;
        }
        final List<QuantityTypes> copied = new ArrayList<>(files.size());
        final Map<ResourceId, QuantityTypes> fileMap = new HashMap<>();
        final Map<XiniType, ResourceId> typeMap = new HashMap<>();
        int complete = 0;
        int index = 0;
        for (final QuantityTypes quantities : files) {
            final QuantityTypes checked = Objects.requireNonNull(quantities, "files[" + index + "]");
            if (fileMap.putIfAbsent(checked.resource(), checked) != null) {
                throw new IllegalArgumentException("a quantity catalog contains a resource more than once");
            }
            copied.add(checked);
            for (final QuantityDeclaration declaration : checked.declarations()) {
                final XiniType type = declaration.type();
                if (type != null) {
                    final QuantityDeclaration found = checked.find(type.name());
                    if (found != null && type.equals(found.type())) {
                        typeMap.putIfAbsent(type, checked.resource());
                    }
                    complete++;
                }
            }
            index++;
        }
        return new QuantityCatalog(List.copyOf(copied), Map.copyOf(fileMap), Map.copyOf(typeMap), complete);
    }

    /**
     * Finds a complete quantity type declared by one exact file.
     *
     * @param file exact declaring resource
     * @param name quantity-type name in any Unicode normalization form
     * @return the complete non-optional type, or {@code null} when the file, declaration or type is absent
     * @throws NullPointerException if {@code file} or {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniType find(@NotNull final ResourceId file, @NotNull final String name) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(name, "name");
        final QuantityTypes quantities = this.byFile.get(file);
        if (quantities == null) {
            return null;
        }
        final QuantityDeclaration declaration = quantities.find(name);
        return declaration == null ? null : declaration.type();
    }

    /**
     * Finds the first file in catalog order that declares a structurally equal quantity type.
     *
     * @param quantityType non-optional quantity type
     * @return the first matching declaring resource, or {@code null} when no catalog file declares the type
     * @throws NullPointerException if {@code quantityType} is {@code null}
     * @throws IllegalArgumentException if {@code quantityType} is optional or is not a quantity type
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId declaringFile(@NotNull final XiniType quantityType) {
        Objects.requireNonNull(quantityType, "quantityType");
        if (quantityType.kind() != XiniValueKind.QUANTITY || quantityType.isOptional()) {
            throw new IllegalArgumentException("quantityType must be a non-optional quantity type");
        }
        return this.filesByType.get(quantityType);
    }

    /**
     * Returns declaring resources in load order.
     *
     * @return immutable resource list, empty for the empty catalog
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceId> files() {
        final List<ResourceId> result = new ArrayList<>(this.indexes.size());
        for (final QuantityTypes quantities : this.indexes) {
            result.add(quantities.resource());
        }
        return List.copyOf(result);
    }

    /**
     * Compares file indexes in load order.
     *
     * @param other value to compare
     * @return whether both catalogs contain equal ordered file indexes
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final QuantityCatalog that && this.indexes.equals(that.indexes));
    }

    /**
     * Hashes file indexes in load order.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.indexes.hashCode();
    }

    /**
     * Returns file and complete-type counts without declaration names.
     *
     * @return bounded payload-free catalog summary
     */
    @NotNull
    @Override
    public String toString() {
        return "QuantityCatalog[files=" + this.indexes.size() + ", types=" + this.typeCount + ']';
    }
}
