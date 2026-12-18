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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a change started by a function of the host while the checks of another change run is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class CheckEvaluationChangeTest {

    /**
     * Pool whose check asks the host, and a label no check reads.
     */
    @NotNull
    private static final String POOL = """
            #xini 1
            #scripts allow
            script {
              extern fn poke(n: long) -> long;
            }
            [pool]
            current: long = 0
            label: string = "small"
            check asked = host::poke(self.current) >= 0
            """;

    @Test
    @DisplayName("a set from a host function during a check is refused, and the outer change goes on unharmed")
    void nestedSetDuringCheckRefused() {
        final AtomicReference<XiniConfig> target = new AtomicReference<>();
        final AtomicReference<Boolean> armed = new AtomicReference<>(Boolean.FALSE);
        final List<RuntimeException> refused = new CopyOnWriteArrayList<>();
        final HostSignature signature = HostSignature.of("poke", FunctionResultType.of(XiniType.LONG), XiniType.LONG);
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().callerThread()
                        .function(signature, call -> {
                            if (armed.get()) {
                                try {
                                    target.get().set("pool.label", "big");
                                } catch (final IllegalStateException failure) {
                                    refused.add(failure);
                                }
                            }
                            return HostResult.of(XiniValue.of(1L));
                        }).build())
                .build().load(XiniSource.text("app.xini", POOL));
        target.set(config);
        final List<XiniChange> seen = new CopyOnWriteArrayList<>();
        config.onChange(seen::add);
        armed.set(Boolean.TRUE);

        config.set("pool.current", 5);

        assertThat(refused).hasSize(1);
        assertThat(config.getString("pool.label")).isEqualTo("small");
        assertThat(config.getLong("pool.current")).isEqualTo(5);
        assertThat(seen).hasSize(1);
    }
}
