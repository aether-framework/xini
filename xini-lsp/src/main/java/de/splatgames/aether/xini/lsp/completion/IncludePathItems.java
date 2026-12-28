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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.lsp.navigation.IncludingFiles;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/**
 * Files and folders that an include can name.
 *
 * <p>One folder is listed, the one that the path before the caret names. It must lie in a folder of the workspace,
 * first by its written path, which touches no disk, and then by its real path, so that neither {@code ..} nor a link
 * leads out. Without a workspace, the folder of the document takes its place. Whatever lies elsewhere has the same
 * empty answer as a folder that does not exist. No file is opened.
 *
 * <p>Documents that are open in the editor count as files, also before they are saved.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class IncludePathItems {

    /**
     * Largest number of names kept that start with what is typed. Other names are read but not kept beyond what tells
     * that the folder is larger than {@link #MAX_ENTRIES}.
     */
    static final int MAX_NAMES = 20_000;

    /**
     * Largest number of entries whose kind is looked up, which costs one access to the disk each.
     */
    static final int MAX_ENTRIES = 1_000;

    /**
     * Longest time for reading the names, and again for looking up their kinds. A network drive can take
     * milliseconds for each entry.
     */
    static final long MAX_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    /**
     * Longest time that a request waits for the disk. A drive that hangs does not answer in any time, and the bounds
     * above are only looked at between two accesses.
     */
    private static final long MAX_WAIT_NANOS = TimeUnit.SECONDS.toNanos(2);

    /**
     * How many listings may be under way, those included that hang on a disk and that no request waits for any more.
     */
    private static final Semaphore LISTINGS = new Semaphore(4);

    /**
     * The order inside one group of items.
     */
    @NotNull
    private static final Comparator<String> BY_NAME =
            String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    /**
     * Token of the request.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Access to the file system.
     */
    @NotNull
    private final Disk disk;

    /**
     * Source of the time in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * Path of the document.
     */
    @NotNull
    private final Path document;

    /**
     * Folder of the document, against which includes are resolved.
     */
    @NotNull
    private final Path base;

    /**
     * Path before the caret as written, with its last slash, or empty.
     */
    @NotNull
    private final String written;

    /**
     * The quote around the path.
     */
    private final char quote;

    /**
     * What the path holds between its last slash and the caret.
     */
    @NotNull
    private final String typed;

    /**
     * Folders that a path may lead into.
     */
    @NotNull
    private final List<Path> roots;

    /**
     * Files of the open documents.
     */
    @NotNull
    private final List<Path> open = new ArrayList<>();

    /**
     * Files that the other include lines of the document name.
     */
    @NotNull
    private final Set<Path> included;

    /**
     * Whether something was left out because of a bound.
     */
    private boolean cut;

    /**
     * Creates the search for one request.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what stands around the caret
     * @param disk access to the file system
     * @param clock source of the time in nanoseconds
     * @param document the path of the document
     * @param base the folder of the document
     */
    private IncludePathItems(@NotNull final FeatureContext context,
                             final int offset,
                             @NotNull final CaretContext.IncludePath caret,
                             @NotNull final Disk disk,
                             @NotNull final LongSupplier clock,
                             @NotNull final Path document,
                             @NotNull final Path base) {
        final String text = context.text().asString();
        this.cancellation = context.cancellation();
        this.disk = disk;
        this.clock = clock;
        this.document = document;
        this.base = base;
        this.written = caret.directory();
        this.quote = text.charAt(caret.word().start() - this.written.length() - 1);
        this.typed = text.substring(caret.word().start(), offset);
        this.roots = roots(context, base);
        final Analysis analysis = context.analysis();
        for (final FileId id : analysis.openFiles()) {
            context.cancellation().checkCancelled();
            final Path file = analysis.path(id).resource().toPath();
            if (file != null) {
                this.open.add(file);
            }
        }
        this.included = this.included(context, offset);
    }

    /**
     * Lists what may stand at the caret.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what stands around the caret
     * @return folders with a slash at their end, then the files that the document does not include yet
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final CaretContext.IncludePath caret) {
        return complete(context, offset, caret, Disk.LOCAL, System::nanoTime);
    }

    /**
     * Lists what may stand at the caret, with another file system and clock.
     *
     * <p>When a slash follows the word, only folders fit. They replace that slash too, because they bring their own.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what stands around the caret
     * @param disk access to the file system
     * @param clock source of the time in nanoseconds
     * @return folders, files and included files in this order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static CompletionList complete(@NotNull final FeatureContext context,
                                   final int offset,
                                   @NotNull final CaretContext.IncludePath caret,
                                   @NotNull final Disk disk,
                                   @NotNull final LongSupplier clock) {
        final List<CompletionItem> modules = modules(context, offset, caret);
        final boolean prefixed = context.text().asString().substring(caret.word().start(), offset).indexOf(':') >= 0;
        if (prefixed) {
            return CompletionList.of(caret.word(), modules);
        }
        final Path document = context.path().resource().toPath();
        final Path base = document == null ? null : document.getParent();
        if (base == null) {
            return CompletionList.of(caret.word(), modules);
        }
        final int end = caret.word().end();
        final boolean inside = end < context.text().length() && context.text().charAt(end) == '/';
        final TextRange range = inside ? TextRange.of(caret.word().start(), end + 1) : caret.word();
        final IncludePathItems search = new IncludePathItems(context, offset, caret, disk, clock, document, base);
        final CompletionList listed = search.listed(range, !inside);
        if (inside || modules.isEmpty()) {
            return listed;
        }
        final List<CompletionItem> items = new ArrayList<>(listed.items());
        items.addAll(modules);
        return CompletionList.of(listed.range(), items).withIncomplete(listed.isIncomplete());
    }

    /**
     * Lists the modules of the standard library that an include reaches with the prefix {@code xini:}.
     *
     * <p>They are offered only where a module may stand: at language version 1.1 and later, at the start of the path,
     * and while what is typed can still become the prefix or already begins with it. A module that another include
     * directive of the file names already is left out.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what stands around the caret
     * @return the items, in the order of the module names
     */
    @NotNull
    private static List<CompletionItem> modules(@NotNull final FeatureContext context, final int offset,
                                                @NotNull final CaretContext.IncludePath caret) {
        if (!caret.directory().isEmpty()
                || !LibraryModules.isAvailable(XiniLanguage.detectLevel(context.text(), null, context.text().name()))) {
            return List.of();
        }
        final String prefix = LibraryModules.SCHEME + ':';
        final String typed = context.text().asString().substring(caret.word().start(), offset);
        if (!prefix.startsWith(typed) && !typed.startsWith(prefix)) {
            return List.of();
        }
        final Set<String> included = new HashSet<>(otherIncludes(context, offset));
        final List<CompletionItem> items = new ArrayList<>();
        for (final String module : LibraryModules.includable()) {
            if (included.contains(prefix + module)) {
                continue;
            }
            items.add(CompletionItem.of(prefix + module, CompletionKind.MODULE)
                    .withDetail("standard library module xini." + module));
        }
        return items;
    }

    /**
     * Runs the listing on a thread of its own and waits for it no longer than {@link #MAX_WAIT_NANOS}, because a call
     * to a drive that hangs can neither be bounded nor interrupted. The thread is a platform thread, so that a hanging
     * call holds no carrier of the server's virtual threads.
     *
     * @param range the range that an item replaces
     * @param files whether files are wanted beside folders
     * @return the answer, empty and incomplete when the disk does not answer in time
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the listing fails for a reason that no caller expects
     */
    @NotNull
    private CompletionList listed(@NotNull final TextRange range, final boolean files) {
        final CompletionList none = CompletionList.of(range, List.of());
        if (!LISTINGS.tryAcquire()) {
            return none.withIncomplete(true);
        }
        final FutureTask<List<CompletionItem>> listing = new FutureTask<>(() -> this.items(files));
        Thread.ofPlatform().daemon().name("xini-include-paths").start(() -> {
            try {
                listing.run();
            } finally {
                LISTINGS.release();
            }
        });
        final long start = System.nanoTime();
        while (true) {
            this.cancellation.checkCancelled();
            try {
                return CompletionList.of(range, listing.get(10, TimeUnit.MILLISECONDS)).withIncomplete(this.cut);
            } catch (final TimeoutException waiting) {
                if (System.nanoTime() - start > MAX_WAIT_NANOS) {
                    return none.withIncomplete(true);
                }
            } catch (final ExecutionException failed) {
                if (failed.getCause() instanceof final Error error) {
                    throw error;
                }
                if (failed.getCause() instanceof IOException || failed.getCause() instanceof SecurityException
                        || failed.getCause() instanceof InvalidPathException) {
                    return none;
                }
                if (failed.getCause() instanceof final RuntimeException broken) {
                    throw broken;
                }
                throw new IllegalStateException(failed.getCause());
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return none.withIncomplete(true);
            }
        }
    }

    /**
     * Finds the folder, lists it and builds the items.
     *
     * @param files whether files are wanted beside folders
     * @return the items in their order
     * @throws IOException if the folder cannot be read
     */
    @NotNull
    private List<CompletionItem> items(final boolean files) throws IOException {
        final Path folder = this.written.isEmpty() ? this.base
                : this.target(this.written.substring(0, this.written.length() - 1));
        // A folder that leaves the workspace by its spelling is not looked at. Where the document itself is not
        // spelled below a workspace folder, a link is in the way, and only the real paths tell.
        if (folder == null || !isInside(folder, this.roots) && isInside(this.base, this.roots)) {
            return List.of();
        }
        final List<Path> realRoots = new ArrayList<>();
        for (final Path root : this.roots) {
            try {
                realRoots.add(this.disk.real(root));
            } catch (final IOException missing) {
                // a workspace folder that is gone holds nothing, and the others still count
            }
        }
        final Path real = this.real(folder);
        if (real != null ? !isInside(real, realRoots) : !isInside(folder, this.roots)) {
            return List.of();
        }
        final Map<String, Boolean> entries = new HashMap<>();
        if (real != null) {
            this.look(real, realRoots, entries);
        }
        this.addOpen(folder, real, realRoots, entries);
        if (folder.equals(this.base) || real != null && real.equals(this.real(this.base))) {
            entries.keySet().removeIf(name -> Path.of(name).equals(this.document.getFileName()));
        }
        return this.ordered(folder, entries, files);
    }

    /**
     * Returns the folders that a path may lead into.
     *
     * @param context the context of the request
     * @param base the folder of the document
     * @return the workspace folders on the disk, or the folder of the document when the editor has no workspace
     */
    @NotNull
    private static List<Path> roots(@NotNull final FeatureContext context, @NotNull final Path base) {
        final List<VfsPath> folders = context.folders();
        if (folders.isEmpty()) {
            return List.of(base);
        }
        final List<Path> roots = new ArrayList<>();
        for (final VfsPath folder : folders) {
            final Path root = folder.resource().toPath();
            if (root != null) {
                roots.add(root.normalize());
            }
        }
        return roots;
    }

    /**
     * Resolves a written path as the loader does, without access to the disk.
     *
     * @param path a path without its quotes
     * @return the file or folder it names, or {@code null} when it is not relative or no include can have it
     * @throws InvalidPathException if the file system has no such path
     */
    @Nullable
    private Path target(@NotNull final String path) {
        return XiniResolvers.checkIncludePath(path) instanceof final IncludePathCheck.Accepted accepted
                && accepted.form() == IncludePathCheck.Form.RELATIVE && !accepted.backslash()
                ? this.base.resolve(accepted.request()).normalize() : null;
    }

    /**
     * Returns the real path of a folder.
     *
     * @param folder the folder
     * @return its path without links, or {@code null} when it does not exist
     * @throws IOException if the path cannot be followed
     */
    @Nullable
    private Path real(@NotNull final Path folder) throws IOException {
        try {
            return this.disk.real(folder);
        } catch (final NoSuchFileException missing) {
            return null;
        }
    }

    /**
     * Returns whether a path lies in one of the folders or is one of them.
     *
     * @param path a path
     * @param roots the folders
     * @return whether one of them holds it
     */
    private static boolean isInside(@NotNull final Path path, @NotNull final List<Path> roots) {
        return roots.stream().anyMatch(path::startsWith);
    }

    /**
     * Reads the entries of a folder.
     *
     * <p>Reading names is cheap and looking up their kinds is not. A folder with more names than can be looked up is
     * therefore narrowed to those that start with what is typed, so that every file can be reached by typing on.
     *
     * @param folder the real path of the folder
     * @param roots the real paths that a link may lead into
     * @param entries receives the names and whether each is a folder
     * @throws IOException if the folder cannot be read
     */
    private void look(@NotNull final Path folder, @NotNull final List<Path> roots,
                      @NotNull final Map<String, Boolean> entries) throws IOException {
        List<String> names = this.names(folder);
        if (names.size() > MAX_ENTRIES) {
            this.cut = true;
            names.removeIf(name -> !this.isTyped(name));
            names.sort(BY_NAME);
            names = names.subList(0, Math.min(names.size(), MAX_ENTRIES));
        }
        final long start = this.clock.getAsLong();
        for (final String name : names) {
            this.cancellation.checkCancelled();
            if (this.clock.getAsLong() - start > MAX_NANOS) {
                this.cut = true;
                return;
            }
            try {
                this.look(folder, name, roots, entries);
            } catch (final IOException unreadable) {
                // an entry that cannot be followed is nothing that an include could read
            }
        }
    }

    /**
     * Reads the names in a folder that an include can write.
     *
     * @param folder the real path of the folder
     * @return the names in the order of the file system
     * @throws IOException if the folder cannot be read
     */
    @NotNull
    private List<String> names(@NotNull final Path folder) throws IOException {
        final List<String> names = new ArrayList<>();
        final long start = this.clock.getAsLong();
        int matching = 0;
        int others = 0;
        try (DirectoryStream<Path> children = this.disk.children(folder)) {
            for (final Path child : children) {
                this.cancellation.checkCancelled();
                if (this.clock.getAsLong() - start > MAX_NANOS) {
                    this.cut = true;
                    break;
                }
                final String name = String.valueOf(child.getFileName());
                if (!this.isWritable(name)) {
                    continue;
                }
                if (!this.isTyped(name)) {
                    if (others <= MAX_ENTRIES) {
                        others++;
                        names.add(name);
                    }
                    continue;
                }
                if (++matching > MAX_NAMES) {
                    this.cut = true;
                    break;
                }
                names.add(name);
            }
        } catch (final DirectoryIteratorException broken) {
            throw broken.getCause();
        }
        return names;
    }

    /**
     * Returns whether a name starts with what is typed, without regard to case.
     *
     * @param name the name of a file or folder
     * @return whether it does
     */
    private boolean isTyped(@NotNull final String name) {
        return name.regionMatches(true, 0, this.typed, 0, this.typed.length());
    }

    /**
     * Returns whether an include can name an entry as it is, between the quotes of this one.
     *
     * @param name the name of a file or folder
     * @return whether it is not hidden, needs no escape and is accepted by the loader
     */
    private boolean isWritable(@NotNull final String name) {
        return !name.startsWith(".") && name.indexOf(this.quote) < 0
                && XiniResolvers.checkIncludePath(this.written + name) instanceof final IncludePathCheck.Accepted path
                && path.form() == IncludePathCheck.Form.RELATIVE && !path.backslash();
    }

    /**
     * Looks up the kind of one entry and adds it when it is a folder or a configuration file inside the workspace.
     *
     * @param folder the real path of the folder
     * @param name the name of the entry
     * @param roots the real paths that a link may lead into
     * @param entries receives the name and whether it is a folder
     * @return whether the entry exists, added or not
     * @throws IOException if the entry cannot be followed or read
     */
    private boolean look(@NotNull final Path folder, @NotNull final String name, @NotNull final List<Path> roots,
                      @NotNull final Map<String, Boolean> entries) throws IOException {
        final Path entry = folder.resolve(name);
        BasicFileAttributes attributes;
        try {
            attributes = this.disk.attributes(entry);
            if (attributes.isSymbolicLink() || attributes.isOther()) {
                final Path real = this.disk.real(entry);
                if (!isInside(real, roots)) {
                    return true;
                }
                attributes = this.disk.attributes(real);
            }
        } catch (final NoSuchFileException missing) {
            return false;
        }
        if (attributes.isDirectory()) {
            entries.put(name, true);
        } else if (attributes.isRegularFile() && IncludingFiles.isConfigurationName(name)) {
            entries.put(name, false);
        }
        return true;
    }

    /**
     * Adds what the folder holds only in the editor: documents that are not saved yet, and new folders of such.
     *
     * <p>A document that is on the disk too passes the same check as every entry, so that an open document does not
     * bring back a link that leads out.
     *
     * @param folder the folder as written
     * @param real its real path, or {@code null} when it does not exist
     * @param roots the real paths that a link may lead into
     * @param entries the entries found so far, to which this adds
     */
    private void addOpen(@NotNull final Path folder, @Nullable final Path real, @NotNull final List<Path> roots,
                         @NotNull final Map<String, Boolean> entries) {
        for (final Path file : this.open) {
            this.cancellation.checkCancelled();
            final Path from = file.startsWith(folder) ? folder
                    : real != null && file.startsWith(real) ? real : null;
            if (from == null || file.getNameCount() == from.getNameCount()
                    || !IncludingFiles.isConfigurationName(String.valueOf(file.getFileName()))) {
                continue;
            }
            final String name = file.getName(from.getNameCount()).toString();
            if (entries.containsKey(name) || !this.isWritable(name)) {
                continue;
            }
            try {
                if (real == null || !this.look(real, name, roots, entries)) {
                    entries.put(name, file.getNameCount() > from.getNameCount() + 1);
                }
            } catch (final IOException unreadable) {
                // the disk has something of this name that no include could read
            }
        }
    }

    /**
     * Builds the items. A file that another include line names already is left out, because including it twice is
     * reported.
     *
     * @param folder the folder as written
     * @param entries the names and whether each is a folder
     * @param files whether files are wanted beside folders
     * @return folders, then files, each group by name
     */
    @NotNull
    private List<CompletionItem> ordered(@NotNull final Path folder, @NotNull final Map<String, Boolean> entries,
                                         final boolean files) {
        final List<String> folders = new ArrayList<>();
        final List<String> fresh = new ArrayList<>();
        entries.forEach((name, isFolder) -> {
            if (isFolder) {
                folders.add(name);
            } else if (files && !this.included.contains(folder.resolve(name))) {
                fresh.add(name);
            }
        });
        final List<CompletionItem> items = new ArrayList<>(entries.size());
        folders.sort(BY_NAME);
        folders.forEach(name -> items.add(CompletionItem.of(name + '/', CompletionKind.FOLDER)));
        fresh.sort(BY_NAME);
        fresh.forEach(name -> items.add(CompletionItem.of(name, CompletionKind.FILE)));
        return items;
    }

    /**
     * Collects the files that the header of the document names in its other include lines.
     *
     * @param context the context of the request
     * @param offset the caret, whose own include line does not count
     * @return the paths as written, resolved against the folder of the document
     */
    @NotNull
    private Set<Path> included(@NotNull final FeatureContext context, final int offset) {
        final Set<Path> included = new HashSet<>();
        for (final String path : otherIncludes(context, offset)) {
            try {
                final Path target = this.target(path);
                if (target != null) {
                    included.add(target);
                }
            } catch (final InvalidPathException elsewhere) {
                // a name that this file system cannot hold names none of the entries
            }
        }
        return included;
    }

    /**
     * Returns the paths that the other include directives of the header write.
     *
     * @param context the context of the request
     * @param offset the caret, whose own directive is left out
     * @return the paths in the order of the directives
     */
    @NotNull
    private static List<String> otherIncludes(@NotNull final FeatureContext context, final int offset) {
        final List<String> written = new ArrayList<>();
        final SyntaxNode header = context.syntax().tree().root().child(XiniKind.HEADER.kind());
        if (header == null) {
            return written;
        }
        for (final SyntaxNode node : header.descendants()) {
            context.cancellation().checkCancelled();
            if (!node.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind())
                    || node.range().start() <= offset && offset <= node.range().end()) {
                continue;
            }
            final String path = IncludingFiles.writtenPath(new IncludeDirectiveView(node));
            if (path != null) {
                written.add(path);
            }
        }
        return written;
    }

    /**
     * The accesses to the file system that a listing needs. None of them reads a file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    interface Disk {

        /**
         * The file system of this machine.
         */
        @NotNull
        Disk LOCAL = new Disk() {
        };

        /**
         * Follows the links in a path.
         *
         * @param path a file or folder
         * @return its real path
         * @throws IOException if it does not exist or cannot be followed
         */
        @NotNull
        default Path real(@NotNull final Path path) throws IOException {
            return path.toRealPath();
        }

        /**
         * Opens the listing of a folder.
         *
         * @param folder the folder
         * @return its entries, to be closed by the caller
         * @throws IOException if it cannot be read
         */
        @NotNull
        default DirectoryStream<Path> children(@NotNull final Path folder) throws IOException {
            return Files.newDirectoryStream(folder);
        }

        /**
         * Reads what an entry is, for a link the link itself.
         *
         * @param entry the entry
         * @return its attributes
         * @throws IOException if it does not exist or cannot be read
         */
        @NotNull
        default BasicFileAttributes attributes(@NotNull final Path entry) throws IOException {
            return Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
    }
}
