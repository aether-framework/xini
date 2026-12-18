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

package de.splatgames.aether.xini.internal.audit;

import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the audit session below the facade: the report, the snapshot and the diagnostics it hands over.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditSessionTest {

    @Test
    @DisplayName("a readable root gives the report, the snapshot and no forced analysis")
    void auditsAReadableRoot() {
        final AuditOutcome outcome = AuditSession.audit(LoadSettings.defaults(), LoadRoot.memory("a.xini",
                name -> "#xini 1\nk = v\n".getBytes(StandardCharsets.UTF_8), null));

        assertAll(
                () -> assertThat(outcome.report().files()).hasSize(1),
                () -> assertThat(outcome.report().isComplete()).isTrue(),
                () -> assertThat(outcome.snapshot()).isNotNull(),
                () -> assertThat(outcome.shown()).isEmpty(),
                () -> assertThat(outcome.forced()).isFalse());
    }

    @Test
    @DisplayName("an unreadable root gives an empty report that is not complete, no snapshot and one diagnostic")
    void auditsAnUnreadableRoot() {
        final AuditOutcome outcome = AuditSession.audit(LoadSettings.defaults(), LoadRoot.memory("a\\b.xini",
                name -> "k = v\n".getBytes(StandardCharsets.UTF_8), null));

        assertAll(
                () -> assertThat(outcome.report().files()).isEmpty(),
                () -> assertThat(outcome.report().isComplete()).isFalse(),
                () -> assertThat(outcome.snapshot()).isNull(),
                () -> assertThat(outcome.shown()).extracting(shown -> shown.source().code().id())
                        .containsExactly("XINI1405"),
                () -> assertThat(outcome.forced()).isFalse());
    }
}
