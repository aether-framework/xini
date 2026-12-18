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
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the retrying client whose writing function records attempts, with and without the write grant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WritesScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("with the grant the function writes, and a write that breaks the check changes nothing")
    void granted() {
        final Path root = ScenarioFiles.copy(this.tempDir, "writes", "config/retry.xini");
        final List<Object> result =
                WritesScenario.writes(root.resolve("config/retry.xini"), WritesScenario.Profile.DEVELOPMENT);
        assertEquals(List.of(2L, 2L, ScriptFailure.Kind.CHECK_FAILED, 2L,
                new WritesScenario.RetryState(3L, 2L)), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("without the grant the load warns once per writing function and the call is denied")
    void notGranted() {
        final Path root = ScenarioFiles.copy(this.tempDir, "writes", "config/retry.xini");
        final List<Object> result =
                WritesScenario.writes(root.resolve("config/retry.xini"), WritesScenario.Profile.PRODUCTION);
        assertEquals(List.of("XINI2610", "XINI2610", XiniScriptDeniedException.Reason.WRITE_NOT_GRANTED, 0L,
                new WritesScenario.RetryState(3L, 0L)), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a refused call that wrote a saved key leaves it unchanged, unsaved state as before, no event")
    void refusedCallPublishesNothing() {
        final Path root = ScenarioFiles.copy(this.tempDir, "writes", "config/retry.xini");
        final XiniConfig config = Xini.loader()
                .scripts(ScriptPolicy.allow().allowWrites().build())
                .listenerExecutor(Runnable::run)
                .load(root.resolve("config/retry.xini"));
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        try (XiniSubscription subscription = config.onChange(seen::add)) {
            assertNotNull(subscription);
            final XiniFunction tune = config.function("server.tune");
            assertFalse(config.hasUnsavedChanges());
            // tune writes the saved key retries and then the volatile key attempts; 99 breaks the check
            final XiniCallResult refused = tune.tryCall(99L);
            assertTrue(refused.hasErrors());
            assertTrue(refused.writtenPaths().isEmpty());
            assertEquals(0, seen.size());
            assertEquals(3L, config.getLong("server.retries"), "the saved key keeps its value");
            assertEquals(0L, config.getLong("server.attempts"));
            assertFalse(config.hasUnsavedChanges(), "the unsaved state is the state before the call");
            // the same function with a value that passes does change the saved key, so the checks above can fail
            assertEquals(5L, tune.call(Long.class, 5L));
            assertTrue(config.hasUnsavedChanges());
            assertEquals(5L, config.getLong("server.retries"));
            assertFalse(seen.isEmpty());
        }
    }
}
