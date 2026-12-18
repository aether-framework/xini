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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the order and the last-value rule of the write log of one call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WriteLogTest {

    @Test
    @DisplayName("two writes of one key keep one entry with the last value at the first position")
    void lastValueFirstPosition() {
        final XiniPath current = XiniPath.parse("pool.current");
        final XiniPath max = XiniPath.parse("pool.max");
        final WriteLog log = new WriteLog();

        log.put(new KeyWrite(current, XiniValue.of(5), false));
        log.put(new KeyWrite(max, XiniValue.of(64), false));
        log.put(new KeyWrite(current, XiniValue.of(7), false));

        assertAll(
                () -> assertThat(log.writes()).containsExactly(new KeyWrite(current, XiniValue.of(7), false),
                        new KeyWrite(max, XiniValue.of(64), false)),
                () -> assertThat(log.find(current)).isEqualTo(new KeyWrite(current, XiniValue.of(7), false)),
                () -> assertThat(log.find(XiniPath.parse("pool"))).isNull(),
                () -> assertThat(log.isEmpty()).isFalse());
    }

    @Test
    @DisplayName("an empty log has no writes and its list is a snapshot")
    void emptyAndSnapshot() {
        final WriteLog log = new WriteLog();
        final List<KeyWrite> before = log.writes();

        log.put(new KeyWrite(XiniPath.parse("k"), XiniValue.of(1), true));

        assertAll(
                () -> assertThat(before).isEmpty(),
                () -> assertThat(log.writes()).hasSize(1),
                () -> assertThatThrownBy(() -> log.writes().clear()).isInstanceOf(UnsupportedOperationException.class));
    }
}
