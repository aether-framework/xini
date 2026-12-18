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
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolved winners and duplicate provenance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolvedEntryTest {
    @Test
    @DisplayName("the last duplicate wins and is marked exactly once")
    void winner() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=first\na=second\n");
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("a"));
        assertAll(
                () -> assertThat(((XiniValue.Text) entry.value()).value()).isEqualTo("second"),
                () -> assertThat(entry.provenance()).hasSize(2),
                () -> assertThat(entry.provenance().stream().filter(KeyProvenance::isWinner)).hasSize(1),
                () -> assertThat(entry.winner()).isSameAs(entry.provenance().getLast()),
                () -> assertThat(entry.toString()).doesNotContain("first", "second"));
    }
}
