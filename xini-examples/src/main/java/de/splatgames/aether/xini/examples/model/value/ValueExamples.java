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

package de.splatgames.aether.xini.examples.model.value;

import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

/**
 * Supplies compiled regions embedded in the value API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ValueExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private ValueExamples() {
    }

    /**
     * Demonstrates exact quantity creation and conversion.
     *
     * @return quantity text and conversion observations
     */
    @NotNull
    public static List<Object> quantityBasics() {
        // @formatter:off
        // @start region="quantityBasics"
        final XiniQuantity grace = XiniQuantity.of(ticks(), 1_800);
        final String text = grace.text();
        final long seconds = grace.toUnit("sec");
        final String unit = grace.unit().name();
        final long payday = XiniQuantity.of(ticks(), 10, "minute").count();
        return List.of(text, seconds, unit, payday);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates strict and nullable quantity-literal parsing.
     *
     * @return parsed count and rejection of an unknown case variant
     */
    @NotNull
    public static List<Object> quantityParse() {
        // @formatter:off
        // @start region="quantityParse"
        final XiniQuantity grace = XiniQuantity.parse(ticks(), "1minute30sec");
        final XiniQuantity wrongCase = XiniQuantity.tryParse(ticks(), "60T");
        return List.of(grace.count(), wrongCase == null);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates the exact amount of a quantity in one unit.
     *
     * @return the plain amount and the name of its unit
     * @since 0.2.0
     */
    @NotNull
    public static List<Object> quantityAmount() {
        // @formatter:off
        // @start region="quantityAmount"
        final XiniQuantity grace = XiniQuantity.parse(ticks(), "1.5minute");
        final BigDecimal amount = grace.amount();
        final String unit = grace.amountUnit().name();
        return List.of(amount.toPlainString(), unit);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates scalar and composite value views.
     *
     * @return kinds, types, text and Java views
     */
    @NotNull
    public static List<Object> valueBasics() {
        // @formatter:off
        // @start region="valueBasics"
        final XiniValue integer = XiniValue.of(8080);
        final XiniValue text = XiniValue.of("demo");
        final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
        return List.of(integer.kind(), text.type(), list.text(), list.toJava());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates dispatch over the sealed value set, which later minor releases may extend.
     *
     * @param value the value to describe
     * @return a kind-specific description
     */
    @NotNull
    public static String valueSwitch(@NotNull final XiniValue value) {
        // @formatter:off
        // @start region="valueSwitch"
        return switch (value) {
            case XiniValue.Bool(final boolean item, final String source) -> Boolean.toString(item);
            case XiniValue.Int(final BigInteger item, final XiniType type,
                               final boolean adaptable, final String source) -> item.toString();
            case XiniValue.Real item -> item.text();
            case XiniValue.Decimal item -> item.text();
            case XiniValue.Text item -> item.value();
            case XiniValue.DurationValue item -> item.text();
            case XiniValue.PeriodValue item -> item.text();
            case XiniValue.Size item -> item.text();
            case XiniValue.Quantity item -> item.text();
            case XiniValue.Temporal item -> item.text();
            case XiniValue.ListValue item -> item.text();
            case XiniValue.MapValue item -> item.text();
            case XiniValue.Struct item -> item.text();
            case XiniValue.Typed item -> item.value();
            case XiniValue.Script item -> item.text();
            case XiniValue.Secret item -> item.text();
            default -> value.text();
        };
        // @end
        // @formatter:on
    }

    /**
     * Shows the literals that values display.
     *
     * @return a number, a list, a masked value and a script as their display text
     */
    @NotNull
    public static List<String> valueDisplay() {
        // @formatter:off
        // @start region="valueDisplay"
        final XiniValue list = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
        final XiniValue script = new XiniValue.Script(ScriptText.of(" self.base * 2 ", "app.xini", 4, 12));
        final XiniValue secret = XiniValue.secret(XiniValue.of("hunter2"));
        return List.of(XiniValue.of(50).toString(), list.toString(), secret.toString(), script.toString());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates masked and typed value views.
     *
     * @return masked renderings and the payload type, which a mask does not hide
     */
    @NotNull
    public static List<String> maskedValue() {
        // @formatter:off
        // @start region="maskedValue"
        final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));
        return List.of(secret.toString(), secret.text(), secret.type().name());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates retained script source and its masked description.
     *
     * @return the description and exact source
     */
    @NotNull
    public static List<String> scriptSource() {
        // @formatter:off
        // @start region="scriptSource"
        final ScriptText script = ScriptText.of(" self.cores * 2 ", "app.xini", 7, 16);
        return List.of(script.toString(), script.source());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates bundled value diagnostic explanation lookup.
     *
     * @return whether the expected heading starts the explanation
     */
    public static boolean explainValueCode() {
        // @formatter:off
        // @start region="explainValueCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniValueCodes.ELEMENT_TYPE_MISMATCH);
        return explanation.startsWith("# XINI1012");
        // @end
        // @formatter:on
    }

    /**
     * Creates the quantity type used by the quantity region.
     *
     * @return the Ticks quantity type
     */
    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1_200)));
    }
}
