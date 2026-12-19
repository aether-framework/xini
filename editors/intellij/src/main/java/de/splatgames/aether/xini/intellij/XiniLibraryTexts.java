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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Reads the texts the XINI library is declared in from the plugin.
 *
 * <p>The server names a declaration of the library by an address such as {@code xini:prelude/collections/list}. The
 * build packs the texts of the same sources the bundled server is built from, so an address needs no running server.
 * A server selected by {@code XINI_SERVER_JAR} may have other texts; the plugin shows its own.
 *
 * <p>The methods are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryFile
 */
final class XiniLibraryTexts {

    /**
     * Scheme of every library address, with its colon.
     */
    @NotNull
    private static final String PREFIX = "xini:";

    /**
     * Directory of the texts on the class path of the plugin.
     */
    @NotNull
    private static final String DIRECTORY = "/xini-library/";

    /**
     * Names separated by slashes, the only form of a path that is looked up.
     */
    @NotNull
    private static final Pattern PATH = Pattern.compile("[a-z0-9_]++(?:/[a-z0-9_]++)*+");

    /**
     * Prevents construction of the stateless reader.
     */
    private XiniLibraryTexts() {
    }

    /**
     * Tests whether an address belongs to the XINI library, whether or not the library has a text for it.
     *
     * @param uri address sent by the language server
     * @return {@code true} when the scheme is {@code xini}
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    static boolean isLibrary(@NotNull final String uri) {
        return Objects.requireNonNull(uri, "uri").startsWith(PREFIX);
    }

    /**
     * Returns the text of one library address.
     *
     * @param uri address sent by the language server
     * @return the complete text with line feeds as line ends, or {@code null} when the plugin has none for the address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    static String find(@NotNull final String uri) {
        if (!isLibrary(uri)) {
            return null;
        }
        final String path = uri.substring(PREFIX.length());
        if (!PATH.matcher(path).matches()) {
            return null;
        }
        final String resource = DIRECTORY + path + "." + XiniIdentity.FILE_EXTENSION;
        try (InputStream stream = XiniLibraryTexts.class.getResourceAsStream(resource)) {
            return stream == null ? null
                    : new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (final IOException unreadable) {
            return null;
        }
    }
}
