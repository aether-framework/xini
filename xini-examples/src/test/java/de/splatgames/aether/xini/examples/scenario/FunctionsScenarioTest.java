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
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the retrying client that registers a host function and calls a function of its file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionsScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    /**
     * Builds a policy that registers {@code jitter_ms} with the given result type.
     *
     * @param result the result type of the registration
     * @return the policy
     */
    @NotNull
    private static ScriptPolicy jitter(@NotNull final XiniType result) {
        return ScriptPolicy.allow()
                .function(HostSignature.of("jitter_ms", FunctionResultType.of(result), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(10L * call.getLong(0))))
                .build();
    }

    @Test
    @DisplayName("the computed wait, a call of the file's function and a refused call")
    void values() {
        final Path root = ScenarioFiles.copy(this.tempDir, "functions", "retry.xini");
        final List<Object> result = FunctionsScenario.functions(root.resolve("retry.xini"));
        assertEquals(List.of(1530L, 2500L, "long", true, "XINI5006"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a registration whose result type differs from the declaration fails the load")
    void wrongResultTypeFailsLoad() {
        final Path root = ScenarioFiles.copy(this.tempDir, "functions", "retry.xini");
        final XiniLoadResult result = Xini.loader().scripts(jitter(XiniType.INT)).build()
                .tryLoad(root.resolve("retry.xini"));
        assertTrue(result.hasErrors());
        assertTrue(result.codes().contains("XINI2612"), result::render);
    }

    @Test
    @DisplayName("a declared host function the policy does not register fails the load")
    void missingRegistrationFailsLoad() {
        final Path root = ScenarioFiles.copy(this.tempDir, "functions", "retry.xini");
        final XiniLoadResult result = Xini.loader().scripts(ScriptPolicy.allow().build()).build()
                .tryLoad(root.resolve("retry.xini"));
        assertTrue(result.hasErrors());
        assertTrue(result.codes().contains("XINI2611"), result::render);
    }

    @Test
    @DisplayName("tryCall reports every wrong argument list as a result and never throws")
    void tryCallNeverThrows() {
        final Path root = ScenarioFiles.copy(this.tempDir, "functions", "retry.xini");
        final XiniConfig config = Xini.loader().scripts(jitter(XiniType.LONG)).load(root.resolve("retry.xini"));
        final XiniFunction timeout = config.function("server.timeout");
        final List<Object[]> wrong = List.of(new Object[0], new Object[] {1L, 2L}, new Object[] {"five"},
                new Object[] {(Object) null}, new Object[] {1.5}, new Object[] {Long.valueOf(Long.MAX_VALUE)});
        for (final Object[] arguments : wrong) {
            final XiniCallResult result = assertDoesNotThrow(() -> timeout.tryCall(arguments));
            assertNotNull(result);
            assertTrue(result.hasErrors(), result::render);
        }
        assertTrue(timeout.tryCall().hasErrors());
        assertEquals("XINI5006", timeout.tryCall(1L, 2L).diagnostics().getFirst().code());
    }

    @Test
    @DisplayName("a function that never ends stops at the step limit")
    void runawayStopsAtStepLimit() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "functions", "retry.xini");
        final Path file = root.resolve("retry.xini");
        final String spin = "fn spin(n: long) -> long {\n    let mut i = n;\n    loop {\n        i += 1;\n    }\n}\n";
        Files.writeString(file, spin, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        final XiniLimits limits = XiniLimits.defaults()
                .withMaxScriptSteps(100_000)
                .withScriptDeadline(Duration.ofSeconds(30));
        final XiniConfig config = Xini.loader().scripts(jitter(XiniType.LONG)).limits(limits).load(file);
        final XiniFunction runaway = config.function("server.spin");
        final XiniCallResult result = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> runaway.tryCall(1L));
        assertTrue(result.hasErrors());
        final ScriptFailure failure = result.failure();
        assertNotNull(failure);
        assertEquals(ScriptFailure.Kind.STEP_LIMIT, failure.kind());
        assertEquals(1530L, config.getLong("server.wait"));
    }
}
