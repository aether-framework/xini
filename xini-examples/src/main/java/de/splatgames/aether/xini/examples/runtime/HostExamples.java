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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.util.List;
import java.util.Set;

/**
 * Provides compiled examples for the host side of scripts: policies, host functions and their results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private HostExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a policy that grants a clock, random numbers and one environment variable.
     *
     * @return the policy
     */
    @NotNull
    public static ScriptPolicy scriptPolicy() {
        // @formatter:off
        // @start region="scriptPolicy"
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.systemUTC())
                .random(42L)
                .environment(Set.of("APP_REGION"))
                .build();
        return policy;
        // @end
        // @formatter:on
    }

    /**
     * Registers a host function that scales its argument.
     *
     * @return a policy with the function registered
     */
    @NotNull
    public static ScriptPolicy hostFunction() {
        // @formatter:off
        // @start region="hostFunction"
        final HostSignature signature = HostSignature.of(
                "scale", FunctionResultType.of(XiniType.LONG), XiniType.LONG);
        final HostFunction scale = call -> HostResult.of(XiniValue.of(call.getLong(0) * 1_000L));
        return ScriptPolicy.allow()
                .function(signature, scale)
                .build();
        // @end
        // @formatter:on
    }

    /**
     * Implements a host function that answers with an error value for an empty name.
     *
     * @return the host function
     */
    @NotNull
    public static HostFunction hostResult() {
        // @formatter:off
        // @start region="hostResult"
        final HostFunction lookUp = call -> {
            final String name = call.getString(0);
            return name.isEmpty()
                    ? HostResult.error(XiniValue.of("empty name"))
                    : HostResult.of(XiniValue.of(name.length()));
        };
        return lookUp;
        // @end
        // @formatter:on
    }

    /**
     * Registers a host function that doubles a quantity of the type {@code Ticks}.
     *
     * @return a policy with the function registered
     */
    @NotNull
    public static ScriptPolicy hostQuantity() {
        // @formatter:off
        // @start region="hostQuantity"
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final HostSignature signature = HostSignature.of(
                "twice", FunctionResultType.of(ticks), ticks);
        final HostFunction twice = call -> {
            final XiniQuantity wait = call.getQuantity(0);
            return HostResult.of(XiniValue.of(wait.withCount(Math.multiplyExact(wait.count(), 2L))));
        };
        return ScriptPolicy.allow()
                .function(signature, twice)
                .build();
        // @end
        // @formatter:on
    }
}
