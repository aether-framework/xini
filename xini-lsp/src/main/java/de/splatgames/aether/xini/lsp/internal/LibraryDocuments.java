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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Gives the language server the texts of the XINI library under their {@code xini:} addresses.
 *
 * <p>The texts are part of the library and exist in no directory. A loader made by {@link #over(FileLoader)} answers
 * every {@code xini:} address from them, so that a declaration of the library can be the target of a navigation. An
 * editor shows such a target by asking for its text with {@link #REQUEST}.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryTexts
 */
@ApiStatus.Internal
public final class LibraryDocuments {

    /**
     * Protocol method that returns the text of one library address.
     *
     * <p>The parameters are {@code {"uri": string}}. The result is an object whose member {@code text} is the complete
     * text, or {@code null} when the address names no text of the library.
     */
    @NotNull
    public static final String REQUEST = "xini/libraryText";

    /**
     * Scheme of the library addresses, with its colon.
     */
    @NotNull
    static final String PREFIX = "xini:";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibraryDocuments() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a loader that answers library addresses itself and leaves every other path to another loader.
     *
     * <p>A library address without a text is absent. The other loader is never asked for it, so nothing outside the
     * library can stand in for a text of the library. The framework consults the text of an open editor buffer before
     * any loader, so a client that opens an {@code xini:} address with another text replaces the library text for the
     * analysis of this session; {@link #REQUEST} always answers the text of the library itself.
     *
     * @param next loader of every path that is no library address
     * @return a loader as safe for concurrent use as {@code next}
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FileLoader over(@NotNull final FileLoader next) {
        Objects.requireNonNull(next, "next");
        return (@NotNull final VfsPath path, @NotNull final Cancellation cancellation) -> {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(cancellation, "cancellation");
            if (!isLibrary(path)) {
                return next.load(path, cancellation);
            }
            final LibraryPart part = LibraryTexts.find(path.resource());
            return part == null ? null : new LoadedFile(SourceText.of(path.value(), part.text()), List.of());
        };
    }

    /**
     * Returns whether a path is a library address, whether or not the library has a text for it.
     *
     * @param path canonical virtual-file path
     * @return whether the scheme of the path is {@code xini}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isLibrary(@NotNull final VfsPath path) {
        return isLibraryName(Objects.requireNonNull(path, "path").value());
    }

    /**
     * Returns whether the document of a request holds a text of the library: one at a library address, or a source
     * file of the library below a folder with the marker {@value LibraryDocument#MARKER}.
     *
     * <p>No check of ordinary configuration files applies to such a document.
     *
     * @param context context of the request
     * @return whether the document is read by the rules of library files
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean isLibraryDocument(@NotNull final FeatureContext context) {
        return LibraryDocument.isLibrary(Objects.requireNonNull(context, "context"));
    }

    /**
     * Returns whether the name of a source text is a library address, whether or not the library has a text for it.
     *
     * @param name name of a source text, such as {@code xini:clock/time}
     * @return whether the name starts with the scheme {@code xini}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isLibraryName(@NotNull final String name) {
        return Objects.requireNonNull(name, "name").startsWith(PREFIX);
    }

    /**
     * Names the module that a text belongs to.
     *
     * @param source address of the text in the library, such as {@code xini:prelude/collections/list}
     * @return the folder of the module, such as {@code prelude}; empty for another address
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String moduleOf(@NotNull final ResourceId source) {
        final String address = Objects.requireNonNull(source, "source").canonical();
        if (!isLibraryName(address)) {
            return "";
        }
        final String name = address.substring(PREFIX.length());
        final int slash = name.indexOf('/');
        return slash < 0 ? name : name.substring(0, slash);
    }
}
