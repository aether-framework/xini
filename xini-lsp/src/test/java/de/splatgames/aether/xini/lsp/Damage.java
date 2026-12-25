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

package de.splatgames.aether.xini.lsp;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What can happen to a closed file on the disk so that its text cannot be used any more.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
enum Damage {

    /**
     * The file is no UTF-8 any more, because it was saved as Latin-1.
     */
    LATIN_1,

    /**
     * The file was saved as UTF-16 with a byte order mark.
     */
    UTF_16,

    /**
     * The file is larger than the server reads.
     */
    TOO_LARGE,

    /**
     * The server may not read the file, where the system knows such a right.
     */
    UNREADABLE,

    /**
     * The file is gone.
     */
    DELETED,

    /**
     * A folder has the place of the file.
     */
    FOLDER;

    /**
     * Damages a file.
     *
     * @param file the file
     * @throws IOException if the file cannot be changed
     */
    void apply(@NotNull final Path file) throws IOException {
        final String text = Files.readString(file) + "; \u00e4\n";
        switch (this) {
            case LATIN_1 -> Files.write(file, text.getBytes(StandardCharsets.ISO_8859_1));
            case UTF_16 -> Files.write(file, text.getBytes(StandardCharsets.UTF_16));
            case TOO_LARGE -> Files.writeString(file, text + "; a long comment\n".repeat(80_000));
            case UNREADABLE -> {
                final boolean _ = file.toFile().setReadable(false);
            }
            case DELETED -> Files.delete(file);
            case FOLDER -> {
                Files.delete(file);
                Files.createDirectory(file);
            }
            default -> throw new AssertionError(this);
        }
    }
}
