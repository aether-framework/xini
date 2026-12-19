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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.IdeInputs;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An open document that holds a text of the standard library.
 *
 * <p>There are two kinds. A document with an {@code xini:} address is a text as the library ships it. A {@code .xini}
 * file below a folder with a file named {@value #MARKER} is a source file of the library, which somebody works on. Both
 * are read by the rules of library files. Any other file that uses those forms or claims a module of the library stays
 * an ordinary file with its errors, because loading it fails.
 *
 * <p>The marker means something to the editor only. It is looked up through the file loader of the host, so its answer
 * belongs to the revision of the request and is kept by the host.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDocuments
 */
@ApiStatus.Internal
public final class LibraryDocument {

    /**
     * Name of the file that marks the root folder of the library's sources.
     */
    public static final String MARKER = ".xini-library";

    /**
     * Folder below the root that holds the modules of a single file. It is no part of their addresses.
     */
    @NotNull
    public static final String SINGLE_FILE_MODULES = "capability/";

    /**
     * Ending of a source file.
     */
    @NotNull
    public static final String EXTENSION = ".xini";

    /**
     * Largest number of folders above a file that are searched for the marker.
     */
    private static final int MAX_FOLDERS = 64;

    /**
     * Diagnostics between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * The trees of one host. The query reads nothing, so its result lives as long as the host's engine.
     */
    @NotNull
    private static final QueryDef<String, Parses> OF_HOST =
            QueryDef.<String, Parses>builder("xini.lsp.library", (_, _) -> new Parses()).noBackdate().build();

    /**
     * The unit that the ranges of the tree count in.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Root folder of the source tree with its final slash, or {@code null} for a text at its library address.
     */
    @Nullable
    private final String folder;

    /**
     * Address of the text in the library.
     */
    @NotNull
    private final ResourceId source;

    /**
     * Syntax tree of the text.
     */
    @NotNull
    private final SyntaxNode root;

    /**
     * Keeps what is known about one document.
     *
     * @param unit the unit that the ranges of the tree count in
     * @param folder root folder of the source tree, or {@code null}
     * @param source address in the library
     * @param root root of the syntax tree
     */
    private LibraryDocument(@NotNull final SourceUnit unit, @Nullable final String folder,
                            @NotNull final ResourceId source, @NotNull final SyntaxNode root) {
        this.unit = unit;
        this.folder = folder;
        this.source = source;
        this.root = root;
    }

    /**
     * Reads the document of a request when it holds a text of the library.
     *
     * @param context context of the request
     * @return the document, or {@code null} for every ordinary file
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static LibraryDocument of(@NotNull final FeatureContext context) {
        final VfsPath path = Objects.requireNonNull(context, "context").path();
        if (LibraryDocuments.isLibrary(path)) {
            return new LibraryDocument(context.unit(), null, path.resource(), context.syntax().tree().root());
        }
        final String folder = folder(context);
        return folder == null ? null : new LibraryDocument(context.unit(), folder, address(path, folder),
                parse(context).tree().root());
    }

    /**
     * Returns whether the document of a request holds a text of the library.
     *
     * @param context context of the request
     * @return whether {@link #of(FeatureContext)} has an answer
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static boolean isLibrary(@NotNull final FeatureContext context) {
        return LibraryDocuments.isLibrary(context.path()) || folder(context) != null;
    }

    /**
     * Reports what the parser of library files finds in a source file of the library.
     *
     * <p>A text at its library address has no diagnostics, because nobody can repair it there.
     *
     * @param context context of the request
     * @param diagnostics open collector of the host
     * @return whether the document holds a text of the library, so that no check of ordinary files applies
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean report(@NotNull final FeatureContext context, @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (LibraryDocuments.isLibrary(Objects.requireNonNull(context, "context").path())) {
            return true;
        }
        if (folder(context) == null) {
            return false;
        }
        final Cancellation cancellation = context.cancellation();
        final XiniParse parse = parse(context);
        final Set<Integer> secrets = SecretKeyMasking.ambiguousSecretKeys(parse.tree().root(), cancellation);
        int count = 0;
        for (final Diagnostic diagnostic : parse.diagnostics()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            diagnostics.emit(SecretKeyMasking.mask(diagnostic, secrets));
        }
        return true;
    }

    /**
     * Returns the syntax tree of the text by the rules of library files.
     *
     * @return the root of the tree
     */
    @NotNull
    public SyntaxNode root() {
        return this.root;
    }

    /**
     * Returns the unit that the ranges of the tree count in.
     *
     * @return the unit of the document
     */
    @NotNull
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the address of the text in the library.
     *
     * @return the address, such as {@code xini:prelude/collections/list}, also for a source file
     */
    @NotNull
    public ResourceId source() {
        return this.source;
    }

    /**
     * Returns the root folder of the source tree.
     *
     * @return the address of the folder with its final slash, or {@code null} for a text at its library address
     */
    @Nullable
    public String folder() {
        return this.folder;
    }

    /**
     * Looks for the marker in the folders above a document.
     *
     * @param context context of the request
     * @return the address of the folder with its final slash, or {@code null} when no folder has the marker
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static String folder(@NotNull final FeatureContext context) {
        final String path = context.path().value();
        final int scheme = path.indexOf("://");
        if (scheme < 0 || !path.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            return null;
        }
        int end = path.lastIndexOf('/');
        for (int step = 0; step < MAX_FOLDERS && end >= scheme + "://".length(); step++) {
            final String folder = path.substring(0, end + 1);
            if (exists(context, folder + MARKER)) {
                return folder;
            }
            end = path.lastIndexOf('/', end - 1);
        }
        return null;
    }

    /**
     * Returns whether the host has a file.
     *
     * @param context context of the request
     * @param address address of the file
     * @return whether the file could be read
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean exists(@NotNull final FeatureContext context, @NotNull final String address) {
        try {
            return context.resolver().load(ResourceId.parse(address), context.cancellation())
                    instanceof LoadResult.Loaded;
        } catch (final IllegalArgumentException malformed) {
            return false;
        }
    }

    /**
     * Derives the library address of a source file from its place below the root.
     *
     * @param path path of the file
     * @param folder root folder with its final slash
     * @return the address, or that of the file itself when its name fits into none
     */
    @NotNull
    private static ResourceId address(@NotNull final VfsPath path, @NotNull final String folder) {
        final String value = path.value();
        final String name = value.substring(folder.length(), value.length() - EXTENSION.length());
        try {
            return ResourceId.parse(LibraryDocuments.PREFIX + (name.startsWith(SINGLE_FILE_MODULES)
                    ? name.substring(SINGLE_FILE_MODULES.length()) : name));
        } catch (final IllegalArgumentException malformed) {
            return path.resource();
        }
    }

    /**
     * Parses a source file of the library, or takes the tree of an earlier request for the same text.
     *
     * @param context context of the request
     * @return the parse in the unit of the document
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static XiniParse parse(@NotNull final FeatureContext context) {
        final Parses parses = context.query(OF_HOST, IdeInputs.WORKSPACE);
        final SourceUnit unit = context.unit();
        final XiniParse known = parses.find(context.path(), unit);
        if (known != null) {
            return known;
        }
        final XiniParse parse = XiniLanguage.library().parse(unit, context.cancellation());
        parses.keep(context.path(), unit, parse);
        return parse;
    }

    /**
     * The last parse of each source file that is open in one host.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Parses {

        /**
         * Largest number of files.
         */
        private static final int MAX_FILES = 64;

        /**
         * The parses, the oldest first.
         */
        @NotNull
        private final Map<VfsPath, Entry> entries = new LinkedHashMap<>();

        /**
         * Creates an empty cache.
         */
        private Parses() {
            // the parses come with the requests
        }

        /**
         * Returns the parse of a unit.
         *
         * @param path path of the file
         * @param unit the unit
         * @return the parse, or {@code null} when the last one is of another unit
         */
        @Nullable
        private synchronized XiniParse find(@NotNull final VfsPath path, @NotNull final SourceUnit unit) {
            final Entry entry = this.entries.get(path);
            return entry != null && entry.unit() == unit ? entry.parse() : null;
        }

        /**
         * Keeps the parse of a unit in the place of an earlier one of the same file.
         *
         * @param path path of the file
         * @param unit the unit
         * @param parse the parse
         */
        private synchronized void keep(@NotNull final VfsPath path, @NotNull final SourceUnit unit,
                                       @NotNull final XiniParse parse) {
            this.entries.remove(path);
            this.entries.put(path, new Entry(unit, parse));
            if (this.entries.size() > MAX_FILES) {
                this.entries.remove(this.entries.keySet().iterator().next());
            }
        }
    }

    /**
     * One parse and the unit that its ranges count in.
     *
     * @param unit the unit
     * @param parse the parse
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Entry(@NotNull SourceUnit unit, @NotNull XiniParse parse) {
    }
}
