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

package de.splatgames.aether.xini.examples.model.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies compiled regions embedded in the type API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private TypeExamples() {
    }

    /**
     * Demonstrates built-in aliases and composite type names.
     *
     * @return observations from the constructed types
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    public static List<Object> typeBasics() {
        // @formatter:off
        // @start region="typeBasics"
        final boolean alias = XiniType.builtIn("i32") == XiniType.INT;
        final String list = XiniType.listOf(XiniType.INT).name();
        final String optional = XiniType.INT.optional().name();
        final String map = XiniType.mapOf(XiniType.listOf(XiniType.LONG)).name();
        return List.of(alias, list, optional, map);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates a quantity type and shape equality across unit order.
     *
     * @return unit, base-type and equality observations
     */
    @NotNull
    public static List<Object> quantityType() {
        // @formatter:off
        // @start region="quantityType"
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
        final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("minute", 1_200), XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        return List.of(ticks.findUnit("sec").factor(), ticks.baseType(), ticks.equals(reordered));
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates an immutable file-local quantity declaration index.
     *
     * @return units found through normalized declaration lookup
     */
    @NotNull
    public static List<XiniUnit> quantityTypes() {
        // @formatter:off
        // @start region="quantityTypes"
        final ResourceId resource = ResourceId.parse("mem:/game.xini");
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final QuantityDeclaration declaration = new QuantityDeclaration(resource, "Ticks", false,
                de.splatgames.aether.nodes.source.Span.of(0, 0, 32),
                de.splatgames.aether.nodes.source.Span.of(0, 5, 10), XiniType.LONG,
                List.of(new QuantityDeclaration.UnitSite("t",
                                de.splatgames.aether.nodes.source.Span.of(0, 13, 14),
                                de.splatgames.aether.nodes.source.Span.of(0, 17, 18), java.math.BigInteger.ONE),
                        new QuantityDeclaration.UnitSite("sec",
                                de.splatgames.aether.nodes.source.Span.of(0, 20, 23),
                                de.splatgames.aether.nodes.source.Span.of(0, 26, 29),
                                java.math.BigInteger.valueOf(20))), ticks);
        final QuantityTypes quantities = QuantityTypes.of(resource, List.of(declaration));
        final QuantityDeclaration found = Objects.requireNonNull(quantities.find("Ticks"), "Ticks");
        return Objects.requireNonNull(found.type(), "Ticks.type").units();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates unresolved annotation spelling.
     *
     * @return the canonical retained annotation text
     */
    @NotNull
    public static String typeAnnotation() {
        // @formatter:off
        // @start region="typeAnnotation"
        final TypeRef annotation = TypeRef.mapOf(TypeRef.named("string"),
                TypeRef.qualified("app.base", "Ticks").optional());
        return annotation.toString();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates bundled type diagnostic explanation lookup.
     *
     * @return whether the expected heading starts the explanation
     */
    public static boolean explainTypeCode() {
        // @formatter:off
        // @start region="explainTypeCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniTypeCodes.TYPE_MISMATCH);
        return explanation.startsWith("# XINI1102");
        // @end
        // @formatter:on
    }
}
