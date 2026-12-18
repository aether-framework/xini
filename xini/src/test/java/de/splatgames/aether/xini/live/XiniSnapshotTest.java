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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests immutable snapshot metadata and read equivalence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSnapshotTest {

    @Test
    void snapshotHasRootMetadataAndIsUnmodifiable() {
        final XiniSnapshot snapshot = Xini.load(XiniSource.text("app.xini", "k = v\n")).snapshot();
        assertThat(snapshot.files()).singleElement().satisfies(file -> {
            assertThat(file.name()).isEqualTo("mem:/app.xini");
            assertThat(file.level()).isEqualTo(XiniLevel.XINI);
        });
        assertThat(snapshot.revision()).isEqualTo(1);
        assertThatThrownBy(() -> snapshot.files().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotAndConfigurationAnswerAlikeWithoutLeakingValues() {
        final String marker = "zQ7vK9mR2pL4";
        final XiniConfig config = Xini.parse("secret password = " + marker + "\n");
        final XiniSnapshot snapshot = config.snapshot();
        assertThat(snapshot.getString("password")).isEqualTo(config.getString("password")).isEqualTo(marker);
        for (int index = 0; index <= marker.length() - 4; index++) {
            final String window = marker.substring(index, index + 4);
            assertThat(snapshot.toString()).doesNotContain(window);
            assertThat(config.toString()).doesNotContain(window);
        }
    }
}
