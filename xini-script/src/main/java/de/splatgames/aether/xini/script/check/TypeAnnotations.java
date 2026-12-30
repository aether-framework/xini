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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Lowers the type annotations that a body contains to checker types.
 *
 * <p>The seam keeps the type checker free of name resolution for type syntax. An implementation reports its own
 * diagnostics into the sink of the environment it was built for, in the same way as the declaration pass reports them
 * for item signatures ({@code XINI2202}, {@code XINI2204}, {@code XINI2208}, {@code XINI2300}, {@code XINI2305},
 * {@code XINI2320} and others), and returns {@link CheckType#ERROR} after a report.
 *
 * <p>Implementations are confined to the thread that runs the checker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CheckEnvironment
 */
@ApiStatus.Experimental
@FunctionalInterface
public interface TypeAnnotations {

    /**
     * Lowers one annotation of the environment's file.
     *
     * <p>Malformed syntax never throws: the result is {@link CheckType#ERROR} and a diagnostic is reported.
     *
     * @param annotation the annotation syntax
     * @return the lowered type, or {@link CheckType#ERROR} after a report
     * @throws NullPointerException if {@code annotation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    CheckType lower(@NotNull final TypeView annotation);

    /**
     * Returns the seam for a secret script, whose reports offer no name.
     *
     * @return a seam without helps that depend on a name; this seam when it has none
     * @since 0.2.0
     */
    @NotNull
    default TypeAnnotations masked() {
        return this;
    }
}
