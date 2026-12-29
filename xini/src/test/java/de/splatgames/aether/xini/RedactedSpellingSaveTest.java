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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a saved string equal to the placeholder of a redacted export is written quoted.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RedactedSpellingSaveTest {

    /**
     * Setting the string {@code <redacted>} on a key whose old literal is bare saves it quoted, and the file loads.
     *
     * @param key      the edited key
     * @param expected the exact text after the save
     * @param folder   temporary folder
     * @throws IOException if the file cannot be written or read
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "x|#xini 1\\nx = \"<redacted>\"\\ny: string = bar\\n",
            "y|#xini 1\\nx = foo\\ny: string = \"<redacted>\"\\n"})
    void quotedOnSave(@NotNull final String key, @NotNull final String expected, @TempDir @NotNull final Path folder)
            throws IOException {
        final Path file = Files.writeString(folder.resolve("app.xini"), "#xini 1\nx = foo\ny: string = bar\n");
        final XiniConfig config = Xini.loader().build().load(file);

        config.edit(transaction -> transaction.set(key, "<redacted>"));
        config.save();

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(expected.replace("\\n", "\n"));
        assertThat(Xini.loader().build().load(file).getString(key)).isEqualTo("<redacted>");
    }
}
