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

package de.splatgames.aether.xini.internal.quantity;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lists the quantity types that the files of one load declare.
 *
 * <p>The root file comes first, then the other files in load order, where an included file precedes the one that
 * includes it. Inside a file the order is that of the declarations. Types that a file keeps to itself are listed too.
 * Two files may declare the same name, so a name alone finds the first of them. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DeclaredQuantities {

    /**
     * Declared types in listing order.
     */
    @NotNull
    private final @Unmodifiable List<XiniType> types;

    /**
     * Module name of the declaring file per listed type, empty for a file without one.
     */
    @NotNull
    private final @Unmodifiable List<String> modules;

    /**
     * Declaration per listed type.
     */
    @NotNull
    private final @Unmodifiable List<QuantityDeclaration> declarations;

    /**
     * Stores three lists of equal length.
     *
     * @param types declared types in listing order
     * @param modules module name per type, empty for none
     * @param declarations declaration per type
     */
    private DeclaredQuantities(@NotNull final List<XiniType> types, @NotNull final List<String> modules,
                               @NotNull final List<QuantityDeclaration> declarations) {
        this.types = List.copyOf(types);
        this.modules = List.copyOf(modules);
        this.declarations = List.copyOf(declarations);
    }

    /**
     * Collects the types of every file of one load.
     *
     * @param evaluator evaluator that holds the load
     * @param load load key
     * @param cancellation cooperative cancellation token, checked once per file
     * @return declared types in listing order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static DeclaredQuantities of(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<XiniType> types = new ArrayList<>();
        final List<String> modules = new ArrayList<>();
        final List<QuantityDeclaration> declarations = new ArrayList<>();
        ModuleTable table = null;
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, load);
        final List<XiniDocument> documents = new ArrayList<>(graph.documents());
        if (graph.root() != null) {
            // The graph lists the root last.
            documents.addFirst(documents.removeLast());
        }
        for (final XiniDocument document : documents) {
            cancellation.checkCancelled();
            if (document.image() == null) {
                continue;
            }
            final ResourceId resource = document.image().resource();
            for (final QuantityDeclaration declaration : evaluator.get(
                    XiniModelQueries.QUANTITY_TYPES, new FileKey(load, resource)).declarations()) {
                final XiniType type = declaration.type();
                if (type == null) {
                    continue;
                }
                if (table == null) {
                    table = evaluator.get(XiniModelQueries.MODULE_TABLE, load);
                }
                final ModuleName module = table.nameOf(resource);
                types.add(type);
                modules.add(module == null ? "" : module.text());
                declarations.add(declaration);
            }
        }
        return new DeclaredQuantities(types, modules, declarations);
    }

    /**
     * Returns every declared type.
     *
     * @return immutable types in listing order
     */
    @NotNull
    public @Unmodifiable List<XiniType> types() {
        return this.types;
    }

    /**
     * Returns the declaration of every listed type, in listing order.
     *
     * @return unmodifiable list of declarations that are not poisoned
     */
    @NotNull
    public @Unmodifiable List<QuantityDeclaration> declarations() {
        return this.declarations;
    }

    /**
     * Finds the first type of a name.
     *
     * @param name type name
     * @return first listed type, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public XiniType find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final XiniType type : this.types) {
            if (type.name().equals(name)) {
                return type;
            }
        }
        return null;
    }

    /**
     * Finds the type of a name in the files of one module.
     *
     * <p>A module of several files exports what any of its files declares with {@code pub}, so a public declaration
     * answers before one without {@code pub} of the same name in another file of the module.
     *
     * @param module module name of the declaring file
     * @param name type name
     * @return declared type, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public XiniType find(@NotNull final String module, @NotNull final String name) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        if (module.isEmpty()) {
            return null;
        }
        XiniType hidden = null;
        for (int index = 0; index < this.types.size(); index++) {
            if (this.types.get(index).name().equals(name) && this.modules.get(index).equals(module)) {
                if (this.declarations.get(index).isPublic()) {
                    return this.types.get(index);
                }
                if (hidden == null) {
                    hidden = this.types.get(index);
                }
            }
        }
        return hidden;
    }

    /**
     * Returns the number of types.
     *
     * @return bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "DeclaredQuantities[" + this.types.size() + " types]";
    }
}
