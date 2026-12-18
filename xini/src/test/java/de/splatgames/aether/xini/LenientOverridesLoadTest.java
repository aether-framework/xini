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

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves end to end that lenient overrides lower a refused override to a warning and keep the lower value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LenientOverridesLoadTest {

    /**
     * Loads a root that redefines a final definition of an included file, strict and lenient.
     */
    @Test
    void refusedOverrideIsAnErrorUnlessLenientAndTheLowerValueWins() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", "#xini 1\nfinal port = 1\n"));
        final XiniSource source = XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\nport = 2\n");
        final XiniLoadResult strict = Xini.loader().files(files).tryLoad(source);
        final XiniLoadResult lenient = Xini.loader().files(files).lenientOverrides(true).tryLoad(source);

        assertAll(
                () -> assertThat(strict.hasErrors()).isTrue(),
                () -> assertThat(strict.codes()).contains("XINI1600"),
                () -> assertThat(lenient.hasErrors()).isFalse(),
                () -> assertThat(lenient.codes()).contains("XINI1600"),
                () -> assertThat(lenient.config().getInt("port")).isEqualTo(1));
    }
}
