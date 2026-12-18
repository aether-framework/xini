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

package de.splatgames.aether.xini.examples.runtime;

import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostBindings;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Verifies the examples of the host side of scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostExamplesTest {

    @Test
    @DisplayName("the policy example grants clock, random and one variable under ceiling ALLOW")
    void scriptPolicy() {
        final ScriptPolicy policy = HostExamples.scriptPolicy();

        assertEquals(ScriptMode.ALLOW, policy.ceiling());
        assertEquals("ScriptPolicy[ALLOW, 0 functions, clock, random, 1 variables]", policy.toString());
    }

    @Test
    @DisplayName("the host-function example registers a function that scales its argument")
    void hostFunction() {
        final ScriptPolicy policy = HostExamples.hostFunction();
        final HostBindings.Registration registration = policy.functions().find("scale");

        assertNotNull(registration);
        assertEquals(HostResult.of(XiniValue.of(3_000L)), registration.function().call(new OneArgument(
                XiniValue.of(3L))));
    }

    @Test
    @DisplayName("the result example answers an error value for an empty name and a length otherwise")
    void hostResult() {
        assertEquals(HostResult.error(XiniValue.of("empty name")),
                HostExamples.hostResult().call(new OneArgument(XiniValue.of(""))));
        assertEquals(HostResult.of(XiniValue.of(5)),
                HostExamples.hostResult().call(new OneArgument(XiniValue.of("hello"))));
    }

    @Test
    @DisplayName("the quantity example registers a function that doubles a quantity of Ticks")
    void hostQuantity() {
        final HostBindings.Registration registration = HostExamples.hostQuantity().functions().find("twice");

        assertNotNull(registration);
        final XiniType ticks = registration.signature().parameters().getFirst();
        assertEquals(HostResult.of(XiniValue.of(XiniQuantity.of(ticks, 60))), registration.function().call(
                new OneArgument(XiniValue.of(XiniQuantity.of(ticks, 30)))));
    }

    /**
     * Presents one argument to a host function, as the runtime would.
     *
     * @param value the argument
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OneArgument(@NotNull XiniValue value) implements HostCall {

        /**
         * Returns a fixed name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String functionName() {
            return "example";
        }

        /**
         * Returns one.
         *
         * @return one
         */
        @Override
        public int argumentCount() {
            return 1;
        }

        /**
         * Returns the argument.
         *
         * @param index the ignored index
         * @return the argument
         */
        @Nullable
        @Override
        public XiniValue argument(final int index) {
            return this.value;
        }

        /**
         * Returns the argument as text.
         *
         * @param index the ignored index
         * @return the text
         */
        @NotNull
        @Override
        public String getString(final int index) {
            return ((XiniValue.Text) this.value).value();
        }

        /**
         * Returns the argument as a boolean.
         *
         * @param index the ignored index
         * @return the boolean
         */
        @Override
        public boolean getBoolean(final int index) {
            return ((XiniValue.Bool) this.value).value();
        }

        /**
         * Returns the argument as an int.
         *
         * @param index the ignored index
         * @return the int
         */
        @Override
        public int getInt(final int index) {
            return ((XiniValue.Int) this.value).value().intValueExact();
        }

        /**
         * Returns the argument as a long.
         *
         * @param index the ignored index
         * @return the long
         */
        @Override
        public long getLong(final int index) {
            return ((XiniValue.Int) this.value).value().longValueExact();
        }

        /**
         * Returns the argument as a double.
         *
         * @param index the ignored index
         * @return the double
         */
        @Override
        public double getDouble(final int index) {
            return ((XiniValue.Real) this.value).value();
        }

        /**
         * Returns the type of the argument.
         *
         * @param index the ignored index
         * @return the type of the value
         */
        @NotNull
        @Override
        public XiniType parameterType(final int index) {
            return this.value.type();
        }

        /**
         * Returns the type of the argument as the result type.
         *
         * @return the result type
         */
        @NotNull
        @Override
        public FunctionResultType resultType() {
            return FunctionResultType.of(this.value.type());
        }

        /**
         * Returns the argument as a quantity.
         *
         * @param index the ignored index
         * @return the quantity
         */
        @NotNull
        @Override
        public XiniQuantity getQuantity(final int index) {
            return ((XiniValue.Quantity) this.value).value();
        }
    }
}
