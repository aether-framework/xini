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
 * Proves the facade include-depth limit at and one beyond the configured boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxIncludeDepthLimitTest {

    @Test
    void oneIncludeLevelPassesAndTheSecondFails() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "a.xini", "#include 'b.xini'\na = 1\n",
                "b.xini", "b = 2\n"));
        final XiniLoader depthOne = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(1)).build();
        final XiniLoader depthZero = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(0)).build();
        final XiniLoadResult secondLevel = depthOne.tryLoad(XiniSource.text("root.xini", "#include 'a.xini'\n"));
        final XiniLoadResult firstLevel = depthZero.tryLoad(XiniSource.text("root.xini", "#include 'b.xini'\n"));
        assertThat(secondLevel.codes()).contains("XINI1407");
        assertThat(firstLevel.codes()).contains("XINI1407");
        assertThat(depthOne.load(XiniSource.text("root.xini", "#include 'b.xini'\n")).getInt("b"))
                .isEqualTo(2);
    }
}
