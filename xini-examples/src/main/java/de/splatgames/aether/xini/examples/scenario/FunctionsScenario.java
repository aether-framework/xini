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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Computes the wait of a retrying client from a function of its file and a function of the host.
 *
 * <p>The file {@code retry.xini} declares the host function {@code jitter_ms} in its {@code script} block, defines the
 * function {@code timeout} in section {@code server} and computes {@code wait} from both. The host registers
 * {@code jitter_ms} with the signature the file declares, bounds every script by steps and a deadline, reads the
 * computed key like any other value and calls {@code timeout} directly. A call with an argument of the wrong type is
 * a result with an error, not an exception.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FunctionsScenario {

    /**
     * Prevents construction of the scenario container.
     *
     * @throws AssertionError always
     */
    private FunctionsScenario() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads {@code retry.xini} with {@code jitter_ms} registered and calls the function {@code server.timeout}.
     *
     * @param file the retry file to load
     * @return the computed wait, the timeout for five retries, the name of the timeout's result type, whether the call
     *         with a string argument has errors, and the code of its first diagnostic
     * @throws de.splatgames.aether.xini.exception.XiniLoadException if the file cannot be loaded
     * @throws de.splatgames.aether.xini.exception.XiniScriptFailedException if a script fails
     */
    @NotNull
    public static List<Object> functions(@NotNull final Path file) {
        // @formatter:off
        // @start region="scenarioFunctions"
        // The host grants ALLOW and registers jitter_ms exactly as the file declares it.
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("jitter_ms", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(10L * call.getLong(0))))
                .build();
        final XiniLimits limits = XiniLimits.defaults()
                .withMaxScriptSteps(100_000)
                .withScriptDeadline(Duration.ofSeconds(1));
        final XiniConfig config = Xini.loader().scripts(policy).limits(limits).load(file);

        final long wait = config.getLong("server.wait");                 // 1530: a computed key reads like a value

        final XiniFunction timeout = config.function("server.timeout");
        final long fifth = timeout.call(Long.class, 5L);                 // 2500
        final String resultType = timeout.resultType().name();           // "long"

        final XiniCallResult refused = timeout.tryCall("five");          // wrong argument type: no exception
        return List.of(wait, fifth, resultType,
                refused.hasErrors(),                                     // true
                refused.diagnostics().getFirst().code());                // "XINI5006"
        // @end
        // @formatter:on
    }
}
