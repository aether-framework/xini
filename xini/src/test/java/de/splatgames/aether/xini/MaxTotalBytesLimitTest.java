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
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the facade total-byte limit at and one below the exact graph size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxTotalBytesLimitTest {

    @Test
    void exactGraphSizePassesAndOneLessFails() {
        final String root = "#include 'a.ini'\n";
        final String included = ";123456789";
        final long total = (long) root.getBytes(StandardCharsets.UTF_8).length
                + included.getBytes(StandardCharsets.UTF_8).length;
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("a.ini", included));
        final XiniSource source = XiniSource.text("root.xini", root);
        final XiniLoadResult boundary = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxTotalBytes(total)).tryLoad(source);
        final XiniLoadResult over = Xini.loader().files(files)
                .limits(XiniLimits.defaults().withMaxTotalBytes(total - 1)).tryLoad(source);
        assertThat(boundary.hasErrors()).isFalse();
        assertThat(over.codes()).contains("XINI1412");
    }
}
