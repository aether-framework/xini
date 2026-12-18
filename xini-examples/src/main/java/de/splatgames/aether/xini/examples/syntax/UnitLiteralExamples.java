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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;

/**
 * Demonstrates inspection of amount-and-unit literal shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UnitLiteralExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private UnitLiteralExamples() {
    }

    /**
     * Splits a multipart duration-shaped spelling and inspects its second unit.
     *
     * @return a compact part-count, unit and category summary
     * @throws IllegalArgumentException if the example literal is not unit-shaped
     */
    @NotNull
    public static String unitShape() {
        // @formatter:off
        // @start region="unitShape"
        final UnitLiteralShape shape = UnitLiteralShape.split("1h30min");
        if (shape == null) {
            throw new IllegalArgumentException("not a unit-shaped literal");
        }
        return shape.size() + ":" + shape.unit(1) + ":" + shape.category();
        // @end
        // @formatter:on
    }
}
