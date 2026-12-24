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

package de.splatgames.aether.xini.syntax.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies how a text of a file is brought into a message.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("A text in a message")
final class MessageTextsTest {

    @Test
    @DisplayName("stands on one line, without the blanks at the start of the further lines")
    void oneLine() {
        assertThat(MessageTexts.shortened("[\n  1,\r\n\n\t2\n]", 60)).isEqualTo("[ 1, 2 ]");
        assertThat(MessageTexts.shortened("a  b", 60)).isEqualTo("a  b");
        assertThat(MessageTexts.shortened("a\n", 60)).isEqualTo("a");
        assertThat(MessageTexts.shortened("", 60)).isEmpty();
    }

    @Test
    @DisplayName("is cut behind its longest length, but never inside a character")
    void cut() {
        assertThat(MessageTexts.shortened("abcd", 4)).isEqualTo("abcd");
        assertThat(MessageTexts.shortened("abcde", 4)).isEqualTo("abcd...");
        assertThat(MessageTexts.shortened("abc\n\n\n\nd", 5)).isEqualTo("abc d");
        assertThat(MessageTexts.shortened("abc\uD83D\uDE00e", 4)).isEqualTo("abc...");
        assertThatIllegalArgumentException().isThrownBy(() -> MessageTexts.shortened("a", 0));
    }
}
