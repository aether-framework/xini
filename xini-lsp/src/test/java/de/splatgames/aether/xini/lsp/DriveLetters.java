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

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Compares file addresses as Windows does, where the case of a drive letter means nothing. The server writes a file
 * that the client has not opened with a lower-case drive letter, and a test builds the same address from a path, which
 * writes it in upper case.
 *
 * <p>{@code UsesSearch.upperDrive} does the same for a path in a message, and {@code EditorServer.upperDrive} of
 * {@code xini-conformance} for the addresses of its cases. A change of one of the three is checked against the other
 * two.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DriveLetters {

    /**
     * A file address up to and including its drive letter.
     */
    @NotNull
    private static final Pattern DRIVE = Pattern.compile("file:///([A-Za-z]):");

    /**
     * No instances.
     */
    private DriveLetters() {
    }

    /**
     * Writes the drive letter of every file address in a text in upper case.
     *
     * @param text the text
     * @return the text with upper-case drive letters
     */
    @NotNull
    static String upper(@NotNull final String text) {
        return DRIVE.matcher(text).replaceAll(found -> "file:///" + found.group(1).toUpperCase(Locale.ROOT) + ':');
    }
}
