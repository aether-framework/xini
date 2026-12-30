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

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.JarFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Finds the texts the XINI library is declared in, which the build packs into the jar of the plugin.
 *
 * <p>The server names a text by an address such as {@code xini:prelude/collections/list}. The same text is the entry
 * {@code xini-library/prelude/collections/list.xini} of the plugin's jar, and the IDE opens that entry: files inside a
 * jar are read-only, and they exist on the machine that runs the plugin, wherever the project lives. The file
 * {@code modules.txt} beside the texts lists the modules. A server selected by {@code XINI_SERVER_JAR} may have other
 * texts; the plugin shows its own.
 *
 * <p>The jar is found by its path on disk and not by the address of a resource, because such an address replaces
 * spaces and other characters of the path. All methods are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryIndex
 */
public final class XiniLibrary {

    /**
     * Log of the plugin for a library that cannot be read.
     */
    @NotNull
    private static final Logger LOG = Logger.getInstance(XiniLibrary.class);

    /**
     * Scheme of every library address, with its colon.
     */
    @NotNull
    private static final String PREFIX = "xini:";

    /**
     * Directory of the texts in the jar of the plugin.
     */
    @NotNull
    private static final String DIRECTORY = "xini-library";

    /**
     * End of the name of every library text.
     */
    @NotNull
    private static final String SUFFIX = "." + XiniIdentity.FILE_EXTENSION;

    /**
     * Names separated by slashes, the only form of a path that is looked up.
     */
    @NotNull
    private static final Pattern PATH = Pattern.compile("[a-z0-9_]++(?:/[a-z0-9_]++)*+");

    /**
     * Directory of the texts after the first successful search, replaced when the IDE has dropped it.
     */
    @Nullable
    private static volatile VirtualFile base;

    /**
     * Prevents construction of the holder of the library.
     */
    private XiniLibrary() {
    }

    /**
     * Describes one module of the library, an entry of its own below the external libraries of a project.
     *
     * @param name name of the module, such as {@code xini:prelude}
     * @param version version of XINI the module belongs to
     * @param path path of the module below the directory of the texts, a directory or a single text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Module(@NotNull String name, @NotNull String version, @NotNull String path) {

        /**
         * Creates the description of one module.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        Module {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(path, "path");
        }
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
     * Returns the path of the text of an address below the directory of the texts.
     *
     * @param uri address sent by the language server
     * @return the path, such as {@code prelude/core/any.xini}, or {@code null} when the plugin has no such text
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    static String entry(@NotNull final String uri) {
        if (!isLibrary(uri)) {
            return null;
        }
        final String path = uri.substring(PREFIX.length());
        if (!PATH.matcher(path).matches()) {
            return null;
        }
        final String entry = path + SUFFIX;
        return XiniLibrary.class.getResource("/" + DIRECTORY + "/" + entry) == null ? null : entry;
    }

    /**
     * Returns the address of a path below the directory of the texts.
     *
     * @param entry path of a file with slashes, such as {@code prelude/core/any.xini}
     * @return the address, or {@code null} when the path does not have the form of a library text
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @Nullable
    static String addressOf(@NotNull final String entry) {
        if (!Objects.requireNonNull(entry, "entry").endsWith(SUFFIX)) {
            return null;
        }
        final String path = entry.substring(0, entry.length() - SUFFIX.length());
        return PATH.matcher(path).matches() ? PREFIX + path : null;
    }

    /**
     * Returns the text of one library address.
     *
     * @param uri address sent by the language server
     * @return the complete text, or {@code null} when the plugin has none for the address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    static String text(@NotNull final String uri) {
        final String entry = entry(uri);
        return entry == null ? null : resource("/" + DIRECTORY + "/" + entry);
    }

    /**
     * Returns the file of one library address.
     *
     * @param uri address sent by the language server
     * @return the read-only file inside the plugin's jar, or {@code null} when the plugin has no text for the address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @Nullable
    static VirtualFile file(@NotNull final String uri) {
        final String entry = entry(uri);
        final VirtualFile directory = entry == null ? null : base();
        return directory == null ? null : directory.findFileByRelativePath(entry);
    }

    /**
     * Returns the address of a file when the file is a library text of this plugin.
     *
     * <p>Every file of a project is asked for its address, so the name and the path are tested before the jar is
     * looked up.
     *
     * @param file file to test
     * @return the address, or {@code null} for every other file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    public static String address(@NotNull final VirtualFile file) {
        Objects.requireNonNull(file, "file");
        if (!file.getName().endsWith(SUFFIX) || !(file.getFileSystem() instanceof JarFileSystem)
                || !file.getPath().contains(JarFileSystem.JAR_SEPARATOR + DIRECTORY + "/")) {
            return null;
        }
        final VirtualFile directory = base();
        final String entry = directory == null ? null : VfsUtilCore.getRelativePath(file, directory, '/');
        return entry == null ? null : addressOf(entry);
    }

    /**
     * Returns the modules of the library in the order they are shown.
     *
     * @return the modules, empty when the plugin was packed without its library
     */
    @NotNull
    static @Unmodifiable List<Module> modules() {
        final String list = resource("/" + DIRECTORY + "/modules.txt");
        if (list == null) {
            LOG.warn("The plugin contains no list of the XINI library modules.");
            return List.of();
        }
        return parseModules(list);
    }

    /**
     * Reads the list of modules: one line each, with the name, the version and the path separated by tabs.
     *
     * @param list complete text of the list
     * @return the modules in the order of the lines; a line of another form is left out
     * @throws NullPointerException if {@code list} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<Module> parseModules(@NotNull final String list) {
        final List<Module> modules = new ArrayList<>();
        for (final String line : Objects.requireNonNull(list, "list").split("\n")) {
            final String[] fields = line.split("\t", -1);
            if (fields.length == 3 && !fields[0].isEmpty()
                    && (PATH.matcher(fields[2]).matches() || addressOf(fields[2]) != null)) {
                modules.add(new Module(fields[0], fields[1], fields[2]));
            }
        }
        return List.copyOf(modules);
    }

    /**
     * Returns the directory that holds the library texts.
     *
     * <p>A thread that may wait for the disk also finds a jar the IDE has not seen yet, as after an update of the
     * plugin. A thread with read access finds only what the IDE can look up without a refresh.
     *
     * @return the directory inside the plugin's jar, or {@code null} when it cannot be found
     */
    @Nullable
    static VirtualFile base() {
        final VirtualFile known = base;
        if (known != null && known.isValid()) {
            return known;
        }
        final String jar = PathManager.getJarPathForClass(XiniLibrary.class);
        if (jar == null) {
            return null;
        }
        final String path = FileUtil.toSystemIndependentName(jar) + JarFileSystem.JAR_SEPARATOR + DIRECTORY;
        final JarFileSystem jars = JarFileSystem.getInstance();
        VirtualFile found = jars.findFileByPath(path);
        final Application application = ApplicationManager.getApplication();
        if (found == null && !application.isReadAccessAllowed()) {
            found = jars.refreshAndFindFileByPath(path);
        }
        if (found != null) {
            base = found;
        }
        return found;
    }

    /**
     * Reads a text file of the plugin.
     *
     * @param name absolute name of the resource
     * @return the complete text, or {@code null} when the plugin has no such file or it cannot be read
     */
    @Nullable
    static String resource(@NotNull final String name) {
        try (InputStream stream = XiniLibrary.class.getResourceAsStream(name)) {
            return stream == null ? null : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            LOG.warn("The file " + name + " of the XINI plugin cannot be read.", unreadable);
            return null;
        }
    }
}
