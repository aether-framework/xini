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

/**
 * Names a prefix operator of the typed tree.
 *
 * <p>{@link #NOT} is the logical negation on {@code boolean} and the bitwise complement on integers; the type of the
 * operand tells which one a back end runs.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BinaryOperator
 */
@ApiStatus.Experimental
public enum UnaryOperator {
    /**
     * Arithmetic negation, written {@code -}.
     */
    NEGATE("-"),
    /**
     * Logical negation of a boolean or bitwise complement of an integer, written {@code !}.
     */
    NOT("!");

    /**
     * Source spelling.
     */
    @NotNull private final String symbol;

    /**
     * Stores the spelling.
     *
     * @param symbol source spelling
     */
    UnaryOperator(@NotNull final String symbol) {
        this.symbol = symbol;
    }

    /**
     * Returns the source spelling of the operator.
     *
     * @return the operator token text
     */
    @NotNull
    public String symbol() {
        return this.symbol;
    }
}
