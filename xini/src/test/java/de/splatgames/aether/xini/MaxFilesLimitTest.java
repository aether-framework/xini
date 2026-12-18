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

import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the facade file-count limit at and one beyond the configured boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxFilesLimitTest {

    @Test
    void twoFilesPassAndAThirdFails() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "a.xini", "a = 1\n",
                "b.xini", "b = 2\n"));
        final XiniLoader loader = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxFiles(2)).build();
        final XiniConfig boundary = loader.load(XiniSource.text("root.xini", "#include 'a.xini'\n"));
        final XiniLoadResult over = loader.tryLoad(XiniSource.text("root.xini",
                "#include 'a.xini'\n#include 'b.xini'\n"));
        assertThat(boundary.getInt("a")).isEqualTo(1);
        assertThat(over.codes()).contains("XINI1408");
    }
}
