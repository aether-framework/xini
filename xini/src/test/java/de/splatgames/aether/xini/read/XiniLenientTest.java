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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests lenient-view identity and triad semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLenientTest {

    @Test
    void viewIsSharedAndStringReadsAreStrict() {
        final XiniConfig config = Xini.load(XiniSource.text("values.ini", "present = 007\n"));
        assertAll(
                () -> assertThat(config.lenient()).isSameAs(config.lenient()),
                () -> assertThat(config.lenient().getString("present")).isEqualTo(config.getString("present")),
                () -> assertThat(config.lenient().findString("missing")).isNull(),
                () -> assertThat(config.lenient().getString("missing", "fallback")).isEqualTo("fallback"),
                () -> assertThat(config.lenient().getInt("missing", 7)).isEqualTo(7));
    }

    @Test
    void fallbackAndFindDoNotHideTypeOrScriptFailures() {
        final XiniConfig config = Xini.load(XiniSource.text("values.xini", """
                #xini 1
                bad = maybe
                computed = ${ one + two }
                """));
        assertAll(
                () -> assertThat(assertThrows(
                        XiniTypeException.class, () -> config.lenient().getBoolean("bad", false)).code())
                        .isEqualTo("XINI5003"),
                () -> assertThat(assertThrows(
                        XiniTypeException.class, () -> config.lenient().findBoolean("bad")).code())
                        .isEqualTo("XINI5003"),
                () -> assertThat(assertThrows(
                        XiniScriptDeniedException.class, () -> config.lenient().getInt("computed", 1)).code())
                        .isEqualTo("XINI5004"),
                () -> assertThat(assertThrows(
                        XiniScriptDeniedException.class, () -> config.lenient().findInt("computed")).code())
                        .isEqualTo("XINI5004"));
    }
}
