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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source origins exposed by resolved entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniOriginTest {
    @Test
    @DisplayName("origins use one-based code-point locations")
    void oneBasedLocation() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[section]\n😀key=value\n");
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("section", "😀key"));
        assertAll(
                () -> assertThat(entry.origin().file().name()).isEqualTo("mem:/app.ini"),
                () -> assertThat(entry.origin().line()).isEqualTo(2),
                () -> assertThat(entry.origin().column()).isEqualTo(1),
                () -> assertThat(entry.origin().toString()).doesNotContain("value"));
    }
}
