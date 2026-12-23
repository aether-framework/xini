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

package de.splatgames.aether.xini.script.internal.type;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.script.check.TypeAnnotations;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Lowers the type annotations of a body in the same way the type table lowers item signatures.
 *
 * <p>The implementation wraps the type lowering of the declaration pass, so a name, an arity or a structural limit is
 * reported with the same code and message ({@code XINI2202}, {@code XINI2204}, {@code XINI2208}, {@code XINI2300},
 * {@code XINI2305}, {@code XINI2320} and the others) and the result is the error type after a report. Aliases are read
 * from the finished type table. The annotations of one body count against a cap of 4,096 diagnostics of their own.
 *
 * <h2>Thread safety</h2>
 * The instance is confined to the thread of the checker it serves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AnnotationLowering implements TypeAnnotations {

    /**
     * Lowering over the type table.
     */
    @NotNull private final TypeLowering lowering;

    /**
     * Stores the lowering.
     *
     * @param lowering lowering over the type table
     */
    private AnnotationLowering(@NotNull final TypeLowering lowering) {
        this.lowering = lowering;
    }

    /**
     * Creates the seam for one file.
     *
     * @param file file whose annotations are lowered
     * @param scopes name resolution of the load
     * @param quantities quantity types declared in the file; the type table answers for every quantity item
     * @param types finished type table, which supplies the lowered aliases and the unit declarations
     * @param diagnostics sink for the annotation diagnostics
     * @param cancellation token polled while lowering
     * @param useSite gives the place of the file for another import; asked only by a report
     * @return a new seam
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static AnnotationLowering of(@NotNull final ResourceId file, @NotNull final ScriptScopes scopes,
                                        @NotNull final QuantityTypes quantities, @NotNull final TypeTable types,
                                        @NotNull final Diagnostics diagnostics,
                                        @NotNull final Cancellation cancellation,
                                        @NotNull final Supplier<Optional<UseSite>> useSite) {
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(quantities, "quantities");
        return new AnnotationLowering(new TypeLowering(file, scopes, types::quantity, types::alias, diagnostics,
                cancellation, new int[1], useSite));
    }

    /**
     * Lowers one annotation.
     *
     * @param annotation the annotation syntax
     * @return the lowered type, or {@link CheckType#ERROR} after a report
     * @throws NullPointerException if {@code annotation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public CheckType lower(@NotNull final TypeView annotation) {
        return this.lowering.lower(annotation);
    }

    /**
     * Returns the same lowering without helps that depend on a name.
     *
     * @return the lowering for a secret script, which counts its reports together with this one
     * @since 0.2.0
     */
    @NotNull
    @Override
    public AnnotationLowering masked() {
        return new AnnotationLowering(this.lowering.masked());
    }
}
