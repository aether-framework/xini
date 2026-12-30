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

package de.splatgames.aether.xini.model.library;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the doc comment reader with arbitrary texts and ranges.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryDocFuzzTest {

    @FuzzTest
    @DisplayName("any text at any offset reads without a failure, and the results lie in the text")
    void readsEveryText(@NotNull final byte[] input) {
        final int selector = input.length == 0 ? 0 : input[0] & 0xFF;
        final String text = new String(input, StandardCharsets.UTF_8);
        final int start = Math.min(selector, text.length());

        for (final LibraryDoc doc : new LibraryDoc[] {
                LibraryDoc.of(text, TextRange.of(start, text.length())), LibraryDoc.file(text)}) {
            assertThat(doc.summary()).doesNotContain("\n");
            for (final LibraryDoc.Example example : doc.examples()) {
                final String block = text.substring(example.range().start(), example.range().end());
                assertThat(block).matches("(?s)(```|~~~).*").contains(example.info());
            }
        }
        assertThat(text).contains(LibraryDoc.head(text, TextRange.of(start, text.length())).lines().findFirst()
                .orElse(""));
    }
}
