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
package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies provenance occurrence and winner metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyProvenanceTest {
    @Test
    @DisplayName("provenance preserves zero-based occurrence order")
    void occurrenceOrder() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\na=2\na=3\n");
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("a"));
        assertThat(entry.provenance()).extracting(KeyProvenance::occurrence).containsExactly(0, 1, 2);
        assertThat(entry.provenance()).extracting(KeyProvenance::isWinner).containsExactly(false, false, true);
    }
}
