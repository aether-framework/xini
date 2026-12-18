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
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the facade syntax path-depth limit at and one beyond the configured boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxPathDepthLimitTest {

    @Test
    void threeSegmentsPassAndTheFourthFails() {
        final XiniLoader loader = Xini.loader().limits(XiniLimits.defaults().withMaxPathDepth(3)).build();
        final XiniLoadResult boundary = loader.tryLoad(XiniSource.text("#xini 1\na.b.c = 1\n"));
        final XiniLoadResult over = loader.tryLoad(XiniSource.text("#xini 1\na.b.c.d = 1\n"));
        assertThat(boundary.hasErrors()).isFalse();
        assertThat(over.codes()).contains("XINI0040");
    }
}
