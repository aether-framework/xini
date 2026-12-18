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

import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniLenient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins that {@code getString} gives the canonical text of a scalar and refuses a list, a map or a section.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringReadTest {

    /**
     * File with scalars and composites.
     */
    private static final String SOURCE = """
            #xini 1
            port = 8080
            timeout = 30s
            values = [1, 2]
            weights = {b = 1, c = 2}
            [section]
            k = v
            """;

    @Test
    @DisplayName("a scalar keeps its canonical text, a list or a map is refused like any type mismatch")
    void strictGetString() {
        final XiniConfig config = Xini.load(XiniSource.text("s.xini", SOURCE));
        assertAll(
                () -> assertThat(config.getString("port")).isEqualTo("8080"),
                () -> assertThat(config.getString("timeout")).isEqualTo("30s"),
                () -> assertThatThrownBy(() -> config.getString("values"))
                        .isInstanceOfSatisfying(XiniException.class,
                                e -> assertThat(e.code()).isEqualTo("XINI5001")),
                () -> assertThatThrownBy(() -> config.getString("weights"))
                        .isInstanceOfSatisfying(XiniException.class,
                                e -> assertThat(e.code()).isEqualTo("XINI5001")),
                () -> assertThatThrownBy(() -> config.getString("section"))
                        .isInstanceOf(XiniMissingKeyException.class),
                () -> assertThatThrownBy(() -> config.getString("values", "fallback"))
                        .isInstanceOfSatisfying(XiniException.class,
                                e -> assertThat(e.code()).isEqualTo("XINI5001")));
    }

    @Test
    @DisplayName("lenient getString follows the strict rule")
    void lenientGetString() {
        final XiniLenient lenient = Xini.load(XiniSource.text("s.xini", SOURCE)).lenient();
        assertAll(
                () -> assertThat(lenient.getString("port")).isEqualTo("8080"),
                () -> assertThatThrownBy(() -> lenient.getString("values"))
                        .isInstanceOfSatisfying(XiniException.class,
                                e -> assertThat(e.code()).isEqualTo("XINI5001")),
                () -> assertThatThrownBy(() -> lenient.getString("weights"))
                        .isInstanceOfSatisfying(XiniException.class,
                                e -> assertThat(e.code()).isEqualTo("XINI5001")));
    }
}
