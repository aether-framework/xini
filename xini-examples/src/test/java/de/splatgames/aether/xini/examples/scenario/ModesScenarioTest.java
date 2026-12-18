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
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Runs the computed-value scenario under the three modes a host can grant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModesScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("deny, text and allow each give their own answer for the computed key")
    void threeModes() {
        final Path root = ScenarioFiles.copy(this.tempDir, "modes", "config/pool.xini");
        final List<Object> result = ModesScenario.modes(root.resolve("config/pool.xini"));
        assertEquals(List.of(4, true, XiniScriptDeniedException.Reason.HOST_GRANTS_DENY, ScriptMode.DENY,
                " self.cpus * 2 ", XiniScriptDeniedException.Reason.HOST_GRANTS_TEXT,
                new ModesScenario.Pool(4, 8), new ModesScenario.Pool(16, 32)), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("without the header request a host that grants allow still runs nothing")
    void silentHeaderDenies() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "modes", "config/pool.xini");
        final Path file = root.resolve("config/pool.xini");
        final String text = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(file, text.replace("#scripts allow\n", ""), StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(file);
        final XiniScriptDeniedException exception =
                assertThrows(XiniScriptDeniedException.class, () -> config.getInt("pool.workers"));
        assertEquals(XiniScriptDeniedException.Reason.HEADER_SILENT, exception.reason());
        assertEquals(ScriptMode.DENY, exception.effectiveMode());
    }

    @Test
    @DisplayName("each deployment profile grants its own script mode")
    void profilesGrantModes() {
        assertEquals(ScriptMode.DENY, ModesScenario.Profile.PRODUCTION.scripts());
        assertEquals(ScriptMode.TEXT, ModesScenario.Profile.STAGING.scripts());
        assertEquals(ScriptMode.ALLOW, ModesScenario.Profile.DEVELOPMENT.scripts());
    }

    @Test
    @DisplayName("a second read of the computed key runs the script once, and a change of a read key runs it again")
    void memoisedRead() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "modes", "config/pool.xini");
        final Path file = root.resolve("config/pool.xini");
        Files.writeString(file, """
                #xini 1
                #scripts allow

                script {
                    extern fn probe(cpus: long) -> long;
                }

                [pool]
                cpus: long = 4
                workers: long = ${ host::probe(self.cpus) * 2 }
                """, StandardCharsets.UTF_8);
        final AtomicInteger evaluations = new AtomicInteger();
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("probe", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> {
                            evaluations.incrementAndGet();
                            return HostResult.of(XiniValue.of(call.getLong(0)));
                        })
                .build();
        final XiniConfig config = Xini.loader().scripts(policy).load(file);
        assertEquals(8L, config.getLong("pool.workers"));
        assertEquals(1, evaluations.get());
        assertEquals(8L, config.getLong("pool.workers"));
        assertEquals(1, evaluations.get(), "the second read is served from the remembered value");
        config.set("pool.cpus", 16L);
        assertEquals(32L, config.getLong("pool.workers"));
        assertEquals(2, evaluations.get(), "a change of a key the script read evaluates it again");
        assertEquals(32L, config.getLong("pool.workers"));
        assertEquals(2, evaluations.get());
    }
}
