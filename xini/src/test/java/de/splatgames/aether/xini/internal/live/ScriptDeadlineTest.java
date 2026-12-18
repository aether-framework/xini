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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests a computed key that runs into the deadline of its evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ScriptDeadlineTest {

    @Test
    @DisplayName("a looping script ends with XINI3015, the thread goes on, and a second read evaluates again")
    void endsByDeadline() {
        final XiniLimits limits = XiniLimits.defaults().withScript(ScriptLimits.defaults()
                .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofMillis(50)));
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).limits(limits).load(XiniSource.text(
                "app.xini", "#xini 1\n#scripts allow\n[s]\nok: int = ${ 1 }\nspin: int = ${ loop { } }\n"));

        final XiniScriptFailedException first = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.spin"));
        final XiniScriptFailedException second = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.spin"));

        assertAll(
                () -> assertThat(first.code()).isEqualTo("XINI3015"),
                () -> assertThat(second.code()).isEqualTo("XINI3015"),
                () -> assertThat(config.getInt("s.ok")).isEqualTo(1),
                () -> assertThat(((LiveConfig) config).state().scripts().log()
                        .evaluations(XiniPath.parse("s.spin"))).isEqualTo(2L));
    }
}
