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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Finds the files of a workspace that can include a document, directly or through other files.
 *
 * <p>A file counts when one of its {@code #include} lines names the document, or a file that counts, seen from its own
 * folder. Files are compared behind their links, and upper and lower case are the same. Conditions are not evaluated,
 * so only a load of a found file decides whether it includes the document.
 *
 * <p>What a file holds decides and not its name: every file of the given folders is read, up to the size that a load
 * accepts, and one with an include line of XINI counts. The search skips the output folders of common tools, which hold
 * copies, and the folders in which tools keep their own data, such as {@code .git}; other hidden folders are searched.
 * A folder with an entry {@code .git} is another checkout of a project and is not searched either, unless it holds the
 * document or is a workspace folder itself. The search enters no symbolic link. A file that is no text or larger than a
 * load accepts is skipped, because no load can read it either, and so is a backup such as {@code base.xini.bak}.
 *
 * <h2>Memory</h2>
 * The paths in the {@code #include} lines are kept together with the time and size of each file, so the next search
 * reads changed files only. At most {@value #MAX_KNOWN} files and {@value #MAX_REMEMBERED} paths are remembered, and
 * no file that the last whole search did not see.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. Searches at the same time share what they remember and never wait for one another.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class IncludingFiles {

    /**
     * The search that the requests of all documents share, so that a file is read once for all of them.
     */
    @NotNull
    static final IncludingFiles SHARED = new IncludingFiles();

    /**
     * Largest number of files with include lines in one search.
     */
    static final int MAX_FILES = 2_000;

    /**
     * Largest number of files that are remembered, with or without include lines.
     */
    static final int MAX_KNOWN = 50_000;

    /**
     * Largest number of files and folders of any name that one search passes.
     */
    private static final int MAX_VISITED = 100_000;

    /**
     * Says which bound a search reached that is not complete although it had time.
     */
    static final String TOO_MANY = "The workspace has more than " + MAX_FILES + " files with include lines or more "
            + "than " + MAX_VISITED + " files in all, which is more than one search reads";

    /**
     * Largest number of include paths kept for one file, the number of include lines that a load follows.
     */
    private static final int MAX_INCLUDES = LoadLimits.defaults().maxIncludeRequests();

    /**
     * Largest number of include paths of all files that is remembered for the next search.
     */
    private static final int MAX_REMEMBERED = 100_000;

    /**
     * Reads files as the language server does, up to the size that a load accepts.
     */
    @NotNull
    private static final SourceLoader LOADER = SourceLoader.strict()
            .withMaxBytes(LoadLimits.defaults().maxFileBytes());

    /**
     * Names of folders that hold the output or the own data of tools.
     */
    @NotNull
    private static final Set<String> SKIPPED = Set.of("target", "build", "out", "node_modules",
            ".git", ".hg", ".svn", ".idea", ".vscode", ".vs", ".gradle", ".mvn", ".m2", ".npm", ".yarn", ".pnpm-store",
            ".cache", ".venv", ".tox", ".mypy_cache", ".pytest_cache", ".ruff_cache", ".terraform", ".next", ".nuxt",
            ".turbo", ".parcel-cache", ".kotlin", ".bloop", ".metals", ".bsp");

    /**
     * The ends of the names of files that editors and tools keep beside the one they change.
     */
    @NotNull
    private static final List<String> BACKUPS = List.of(".bak", ".orig", ".rej", ".tmp", ".swp", "~");

    /**
     * The entry of a checkout, a folder or in further working trees a file.
     */
    @NotNull
    private static final String CHECKOUT = ".git";

    /**
     * The keyword of an include line.
     */
    @NotNull
    private static final String INCLUDE = "#include";

    /**
     * The keyword of an include line as it stands in a file.
     */
    private static final byte @NotNull [] INCLUDE_BYTES = INCLUDE.getBytes(StandardCharsets.UTF_8);

    /**
     * What the last searches read; the map is never changed, only replaced.
     */
    @NotNull
    private final AtomicReference<Map<Path, Known>> known = new AtomicReference<>(Map.of());

    /**
     * The number of texts whose include lines {@link #connected} has parsed. A test reads it.
     */
    @NotNull
    private final AtomicInteger parsed = new AtomicInteger();

    /**
     * Returns the number of parsed headers.
     *
     * @return the number
     */
    int parsed() {
        return this.parsed.get();
    }

    /**
     * The include lines of the texts that {@link #connected} was given, by file, at most {@value #MAX_KNOWN} of them.
     * They are parsed again only when the text up to the last include line changes.
     */
    @NotNull
    private final Map<VfsPath, Parsed> headers = new ConcurrentHashMap<>();

    /**
     * The files on the disk that {@link #onDisk} read and no whole pass has, at most {@value #MAX_KNOWN} of them.
     */
    @NotNull
    private final Map<Path, Known> single = new ConcurrentHashMap<>();

    /**
     * Returns the include lines of the text of a file that the server holds, parsed once for each header.
     *
     * @param file the file
     * @param text its text
     * @param cancellation token of the request
     * @return the include lines
     */
    @NotNull
    private Includes held(@NotNull final VfsPath file, @NotNull final SourceText text,
                          @NotNull final Cancellation cancellation) {
        final String header = header(text);
        if (header == null) {
            return Includes.NONE;
        }
        final Parsed earlier = this.headers.get(file);
        if (earlier != null && earlier.header().equals(header)) {
            return earlier.includes();
        }
        this.parsed.incrementAndGet();
        final Includes read = parse(SourceText.of(text.name(), header), cancellation);
        if (earlier != null || this.headers.size() < MAX_KNOWN) {
            this.headers.put(file, new Parsed(header, read));
        }
        return read;
    }

    /**
     * Returns the instance that the requests of a server share, so that each file is read once.
     *
     * @return the shared instance
     */
    @NotNull
    public static IncludingFiles shared() {
        return SHARED;
    }

    /**
     * Creates a search that remembers nothing yet.
     */
    public IncludingFiles() {
        // files are read by the first search
    }

    /**
     * Returns the texts of the open files.
     *
     * @param context the context of a request
     * @param unread is told the path of a file whose text is not known
     * @return the open files, or {@code null} when the text of one is not known
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Unmodifiable
    static List<Open> open(@NotNull final FeatureContext context, @NotNull final Consumer<? super String> unread) {
        final Analysis analysis = context.analysis();
        final List<Open> open = new ArrayList<>();
        for (final FileId file : analysis.openFiles()) {
            context.cancellation().checkCancelled();
            final ParsedFile parsed = context.syntax(file);
            if (parsed == null) {
                unread.accept(UsesSearch.shown(analysis.path(file)));
                return null;
            }
            open.add(new Open(analysis.path(file), parsed.text()));
        }
        return List.copyOf(open);
    }

    /**
     * Returns the folders of the workspace on this machine.
     *
     * @param context the context of a request
     * @return the folders, without addresses that name no local folder
     */
    @NotNull
    @Unmodifiable
    static List<Path> folders(@NotNull final FeatureContext context) {
        final List<Path> folders = new ArrayList<>();
        for (final VfsPath folder : context.folders()) {
            final Path path = folder.resource().toPath();
            if (path != null) {
                folders.add(path);
            }
        }
        return List.copyOf(folders);
    }

    /**
     * Finds the files that can include a document.
     *
     * @param document the document; it is never part of the answer
     * @param open the open documents, whose texts win over the files on disk
     * @param folders the folders to search with everything below them; one that does not exist is skipped
     * @param cancellation token of the request
     * @param spent tells whether the time for the search is over; what was found until then is the answer
     * @return the found files
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    @NotNull
    public Found find(@NotNull final VfsPath document, @NotNull final List<Open> open,
                      @NotNull final List<Path> folders, @NotNull final Cancellation cancellation,
                      @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<VfsPath, Includes> files = new HashMap<>();
        for (final Open file : List.copyOf(Objects.requireNonNull(open, "open"))) {
            cancellation.checkCancelled();
            files.put(file.path(), file.includes(cancellation));
        }
        final Set<VfsPath> opened = Set.copyOf(files.keySet());
        final RealFiles real = new RealFiles();
        final Path own = document.resource().toPath();
        final Walk walk = new Walk(this.known.get(), files, own == null ? null : real.of(own), cancellation,
                Objects.requireNonNull(spent, "spent"));
        final Set<Path> searched = new LinkedHashSet<>(List.copyOf(Objects.requireNonNull(folders, "folders")));
        searched.forEach(folder -> walk.folders.add(real.of(folder)));
        try {
            for (final Path folder : searched) {
                walk.search(folder);
            }
        } finally {
            this.known.updateAndGet(walk::remember);
        }
        final Set<VfsPath> found = including(document, files, real, cancellation);
        final List<VfsPath> addresses = new ArrayList<>(found);
        addresses.removeIf(file -> !opened.contains(file));
        found.removeAll(opened);
        addresses.addAll(found);
        // a link is no root of its own; one that alone leads to the document cannot be searched
        final Set<String> direct = new HashSet<>();
        addresses.stream().filter(file -> !walk.links.contains(file)).forEach(file -> direct.add(identity(file, real)));
        for (final VfsPath file : addresses) {
            if (walk.links.contains(file) && !direct.contains(identity(file, real))) {
                walk.stop(Objects.requireNonNull(file.resource().toPath(), "path"));
            }
        }
        addresses.removeIf(walk.links::contains);
        // one file has one root; an open document stands for the files that link to it
        final Set<String> listed = new HashSet<>();
        listed.add(identity(document, real));
        addresses.removeIf(file -> !listed.add(identity(file, real)));
        final boolean whole = files.entrySet().stream()
                .allMatch(file -> !file.getValue().cut() || listed.contains(identity(file.getKey(), real)));
        return new Found(addresses, !walk.cut && whole, walk.unread != null ? walk.unread : asked(walk, real));
    }

    /**
     * Finds a file or folder that was passed over although a load reads it.
     *
     * @param walk the search, which passed over files and folders that nobody has to read
     * @param real tells which files are the same
     * @return the first one that an include line of a searched file names or leads through, or {@code null}
     */
    @Nullable
    private static Path asked(@NotNull final Walk walk, @NotNull final RealFiles real) {
        if (walk.passed.isEmpty()) {
            return null;
        }
        final Set<Path> named = new HashSet<>();
        walk.files.forEach((file, includes) -> {
            walk.cancellation.checkCancelled();
            for (final Path target : targets(file, includes)) {
                for (final Path written : List.of(target, real.of(target))) {
                    Path part = written;
                    while (part != null && named.add(part)) {
                        part = part.getParent();
                    }
                }
            }
        });
        for (final Path path : walk.passed) {
            walk.cancellation.checkCancelled();
            if (named.contains(path) || named.contains(real.of(path))) {
                return path;
            }
        }
        return null;
    }

    /**
     * Returns the files that include lines link to the given ones, in either direction and over any number of files.
     * The lines of the text that is held and of the text on the disk both count, so a file that includes another one
     * only since a change on the disk is linked too.
     *
     * @param seeds the files that the answer is about
     * @param paths the other files that may be linked
     * @param held the text that is held for a file, or {@code null} for none
     * @param cancellation the cancellation of the request
     * @return the seeds and every path that is linked to one of them
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public Set<VfsPath> connected(@NotNull final Collection<VfsPath> seeds, @NotNull final Collection<VfsPath> paths,
                                  @NotNull final Function<? super VfsPath, @Nullable SourceText> held,
                                  @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(held, "held");
        Objects.requireNonNull(cancellation, "cancellation");
        final RealFiles real = new RealFiles();
        final Set<VfsPath> all = new LinkedHashSet<>(Objects.requireNonNull(seeds, "seeds"));
        all.addAll(Objects.requireNonNull(paths, "paths"));
        final Map<String, List<VfsPath>> named = new HashMap<>();
        final Map<String, Set<String>> linked = new HashMap<>();
        for (final VfsPath file : all) {
            cancellation.checkCancelled();
            final String from = folded(identity(file, real));
            named.computeIfAbsent(from, _ -> new ArrayList<>()).add(file);
            final List<Path> targets = new ArrayList<>();
            final SourceText text = held.apply(file);
            if (text != null) {
                targets.addAll(targets(file, this.held(file, text, cancellation)));
            }
            final Path path = file.resource().toPath();
            final Includes disk = path == null ? null : this.onDisk(path, cancellation);
            if (disk != null) {
                targets.addAll(targets(file, disk));
            }
            for (final Path target : targets) {
                final String to = folded(real.of(target).toString());
                linked.computeIfAbsent(from, _ -> new HashSet<>()).add(to);
                linked.computeIfAbsent(to, _ -> new HashSet<>()).add(from);
            }
        }
        final Set<String> reached = new HashSet<>();
        final Deque<String> open = new ArrayDeque<>();
        for (final VfsPath seed : seeds) {
            open.add(folded(identity(seed, real)));
        }
        while (!open.isEmpty()) {
            cancellation.checkCancelled();
            final String next = open.remove();
            if (reached.add(next)) {
                open.addAll(linked.getOrDefault(next, Set.of()));
            }
        }
        final Set<VfsPath> found = new LinkedHashSet<>(seeds);
        for (final String identity : reached) {
            found.addAll(named.getOrDefault(identity, List.of()));
        }
        return Collections.unmodifiableSet(found);
    }

    /**
     * Returns the number of remembered files.
     *
     * @return at most {@value #MAX_KNOWN}
     */
    int remembered() {
        return this.known.get().size();
    }

    /**
     * Follows the include lines from the document upwards until no file is added.
     *
     * @param document the document
     * @param files the include lines of each file
     * @param real tells which files are the same
     * @param cancellation token of the request
     * @return the files that count, the nearest first and then by address, without the document
     */
    @NotNull
    private static Set<VfsPath> including(@NotNull final VfsPath document,
                                          @NotNull final Map<VfsPath, Includes> files, @NotNull final RealFiles real,
                                          @NotNull final Cancellation cancellation) {
        final Map<String, List<VfsPath>> naming = new HashMap<>();
        files.forEach((file, includes) -> {
            cancellation.checkCancelled();
            for (final Path target : targets(file, includes)) {
                naming.computeIfAbsent(folded(real.of(target).toString()), _ -> new ArrayList<>()).add(file);
            }
        });
        final Set<VfsPath> found = new LinkedHashSet<>();
        final Set<String> asked = new HashSet<>();
        Collection<VfsPath> level = List.of(document);
        while (!level.isEmpty()) {
            final Collection<VfsPath> next = new TreeSet<>();
            for (final VfsPath file : level) {
                cancellation.checkCancelled();
                final String target = folded(identity(file, real));
                if (asked.add(target)) {
                    next.addAll(naming.getOrDefault(target, List.of()));
                }
            }
            next.removeAll(found);
            next.remove(document);
            found.addAll(next);
            level = next;
        }
        return found;
    }

    /**
     * Returns the files that the include lines of one file name, each as written from the folder of that file.
     *
     * @param file the file that holds the lines
     * @param includes its include lines
     * @return the named files; none for an address that names no local file
     */
    @NotNull
    private static List<Path> targets(@NotNull final VfsPath file, @NotNull final Includes includes) {
        final Path path = file.resource().toPath();
        final Path folder = path == null ? null : path.getParent();
        if (folder == null) {
            return List.of();
        }
        final List<Path> targets = new ArrayList<>(includes.requests().size());
        for (final String request : includes.requests()) {
            final Path target = target(folder, request);
            if (target != null) {
                targets.add(target);
            }
        }
        return targets;
    }

    /**
     * Returns the file that an include line names.
     *
     * @param includer the file that holds the line
     * @param include the include line
     * @return the address of the named file, or {@code null} when a load asks for no file for the line or the
     * including file is no file
     */
    @Nullable
    static VfsPath target(@NotNull final ResourceId includer, @NotNull final IncludeDirectiveView include) {
        final String request = request(include);
        if (request == null || !"file".equals(includer.scheme())) {
            return null;
        }
        // resolved on the address itself, as the resolver of the editor's host does when it loads a file: a detour over
        // a local path gives an address such as file:///w/a.xini a drive on Windows, and then no open document or
        // loaded file has that address
        final ResourceId target = includer.resolve(request);
        try {
            return target == null ? null : VfsPath.of(target);
        } catch (final IllegalArgumentException unsupported) {
            return null;
        }
    }

    /**
     * Resolves the path of an include line.
     *
     * @param folder the folder of the including file
     * @param request the path in normal form
     * @return the named file, or {@code null} for a name that the file system cannot hold
     */
    @Nullable
    private static Path target(@NotNull final Path folder, @NotNull final String request) {
        try {
            return folder.resolve(request).normalize();
        } catch (final InvalidPathException unnamable) {
            return null;
        }
    }

    /**
     * Returns the address of a file.
     *
     * @param file the file
     * @return its address, or {@code null} for a name that no address can hold, such as one with a line break
     */
    @Nullable
    private static VfsPath address(@NotNull final Path file) {
        try {
            return VfsPath.of(ResourceId.file(file));
        } catch (final IllegalArgumentException unsupported) {
            return null;
        }
    }

    /**
     * Reports whether the bytes of a file hold the keyword of an include line.
     *
     * @param bytes the bytes
     * @return whether they do
     */
    private static boolean holdsInclude(@NotNull final byte[] bytes) {
        for (int at = 0; at <= bytes.length - INCLUDE_BYTES.length; at++) {
            if (bytes[at] == '#' && Arrays.equals(bytes, at, at + INCLUDE_BYTES.length, INCLUDE_BYTES, 0,
                    INCLUDE_BYTES.length)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns what is the same for all addresses of one file.
     *
     * @param file an address
     * @param real tells which files are the same
     * @return the real path of a local file, else the address
     */
    @NotNull
    private static String identity(@NotNull final VfsPath file, @NotNull final RealFiles real) {
        final Path path = file.resource().toPath();
        return path == null ? file.value() : real.of(path).toString();
    }

    /**
     * Reports whether a file on disk has certain include lines and no others. A file that a search has read and that
     * did not change since is not read again.
     *
     * @param file the file
     * @param requests the written paths
     * @param cancellation token of the request
     * @return whether it names exactly these paths; a file that does not exist names none, and for one that no load
     *         can read the answer is {@code false}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    boolean isWritten(@NotNull final VfsPath file, @NotNull final Set<String> requests,
                      @NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        final Path path = file.resource().toPath();
        if (path == null) {
            return requests.isEmpty();
        }
        final Includes written = this.onDisk(path, cancellation);
        return written != null && written.requests().equals(requests);
    }

    /**
     * Reads the include lines of the text on the disk, or takes them from the last read if the file is unchanged.
     *
     * @param path the file
     * @param cancellation the cancellation of the request
     * @return the include lines, none for a file that does not exist, or {@code null} if the file cannot be read
     */
    @Blocking
    @Nullable
    private Includes onDisk(@NotNull final Path path, @NotNull final Cancellation cancellation) {
        try {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            Known earlier = this.known.get().get(path);
            if (earlier == null || !earlier.isCurrent(attributes)) {
                earlier = this.single.get(path);
            }
            if (earlier != null && earlier.isCurrent(attributes)) {
                return earlier.includes();
            }
            if (!attributes.isRegularFile() || attributes.size() > LOADER.maxBytes()
                    || !(LOADER.decode(String.valueOf(path.getFileName()), Files.readAllBytes(path))
                    instanceof final LoadResult.Loaded loaded)) {
                return null;
            }
            final Includes read = includes(loaded.text(), cancellation);
            if (this.single.size() < MAX_KNOWN || this.single.containsKey(path)) {
                this.single.put(path, new Known(attributes.lastModifiedTime(), attributes.size(),
                        attributes.fileKey(), read));
            }
            return read;
        } catch (final NoSuchFileException _) {
            return Includes.NONE;
        } catch (final IOException _) {
            return null;
        }
    }

    /**
     * Reads the include lines of a text.
     *
     * @param text the text of a file
     * @param cancellation token of the request
     * @return the written paths; none for a text at the INI level, where such a line is a comment
     */
    @NotNull
    private static Includes includes(@NotNull final SourceText text, @NotNull final Cancellation cancellation) {
        final String header = header(text);
        return header == null ? Includes.NONE : parse(SourceText.of(text.name(), header), cancellation);
    }

    /**
     * Cuts a text behind its last include line. Only that part is parsed, which is the header of nearly every file.
     *
     * @param text the text of a file
     * @return the part, or {@code null} when no line of the text can be an include
     */
    @Nullable
    private static String header(@NotNull final SourceText text) {
        final String content = text.asString();
        final int last = content.lastIndexOf(INCLUDE);
        if (last < 0 || XiniLanguage.detectLevel(text, null, text.name()).level() != XiniLevel.XINI) {
            return null;
        }
        int end = last;
        while (end < content.length() && content.charAt(end) != '\n' && content.charAt(end) != '\r') {
            end++;
        }
        return content.substring(0, Math.min(content.length(), end + 1));
    }

    /**
     * Reads the include lines of the header of a text.
     *
     * @param header the text up to its last include line
     * @param cancellation token of the request
     * @return the written paths
     */
    @NotNull
    private static Includes parse(@NotNull final SourceText header, @NotNull final Cancellation cancellation) {
        final Set<String> requests = new LinkedHashSet<>();
        for (final SyntaxNode node : XiniLanguage.xini().parse(SourceUnit.standalone(header), cancellation).tree()
                .root().descendants()) {
            if (!node.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind())) {
                continue;
            }
            final String request = request(new IncludeDirectiveView(node));
            if (request != null && !requests.contains(request)) {
                if (requests.size() == MAX_INCLUDES) {
                    return new Includes(requests, true);
                }
                requests.add(request);
            }
        }
        return new Includes(requests, false);
    }

    /**
     * Returns the path of an include line without its quotes and escapes.
     *
     * @param include the include line
     * @return the path as the file means it, or {@code null} when the line has none that can be read
     * @throws NullPointerException if {@code include} is {@code null}
     */
    @Nullable
    public static String writtenPath(@NotNull final IncludeDirectiveView include) {
        final SyntaxToken path = Objects.requireNonNull(include, "include").path();
        return path == null ? null : StringLiterals.decode(path.kind().equals(XiniKind.STRING.kind())
                ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING, path.text()).value();
    }

    /**
     * Returns whether a file name has one of the two extensions of a configuration file.
     *
     * @param name a file name
     * @return whether it ends with {@code .xini} or {@code .ini}, in upper or lower case
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isConfigurationName(@NotNull final String name) {
        final String lower = folded(Objects.requireNonNull(name, "name"));
        return lower.endsWith(".xini") || lower.endsWith(".ini");
    }

    /**
     * Returns the path that an include line asks for.
     *
     * @param include the include line
     * @return the path in normal form, or {@code null} when a load would not ask for it
     */
    @Nullable
    private static String request(@NotNull final IncludeDirectiveView include) {
        final String written = writtenPath(include);
        return written != null
                && XiniResolvers.checkIncludePath(written) instanceof final IncludePathCheck.Accepted accepted
                ? accepted.request() : null;
    }

    /**
     * Folds the case of a file name for comparison.
     *
     * @param name a file name
     * @return the name in lower case
     */
    @NotNull
    private static String folded(@NotNull final String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * An open document. Its include lines are read once, whatever number of searches asks for them.
     *
     * <h2>Thread safety</h2>
     * Thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    public static final class Open {

        /**
         * Its address.
         */
        @NotNull
        private final VfsPath path;

        /**
         * Its text in the editor.
         */
        @NotNull
        private final SourceText text;

        /**
         * Its include lines, or {@code null} until a search needs them. Two threads may read them at the same time and
         * find the same.
         */
        @Nullable
        private volatile Includes includes;

        /**
         * Creates an open document.
         *
         * @param path its address
         * @param text its text in the editor
         * @throws NullPointerException if an argument is {@code null}
         */
        public Open(@NotNull final VfsPath path, @NotNull final SourceText text) {
            this.path = Objects.requireNonNull(path, "path");
            this.text = Objects.requireNonNull(text, "text");
        }

        /**
         * Returns the address of the document.
         *
         * @return the address
         */
        @NotNull
        public VfsPath path() {
            return this.path;
        }

        /**
         * Returns the text of the document in the editor.
         *
         * @return the text
         */
        @NotNull
        public SourceText text() {
            return this.text;
        }

        /**
         * Returns the paths that the include lines name.
         *
         * @param cancellation token of the request
         * @return the written paths, which decide what the document includes
         * @throws de.splatgames.aether.nodes.control.CancelledException if the text was not read before and
         *         cancellation is observed
         */
        @NotNull
        @Unmodifiable
        Set<String> requests(@NotNull final Cancellation cancellation) {
            return this.includes(cancellation).requests();
        }

        /**
         * Returns the include lines and reads them if nobody did before.
         *
         * @param cancellation token of the request
         * @return the include lines
         */
        @NotNull
        private Includes includes(@NotNull final Cancellation cancellation) {
            final Includes known = this.includes;
            if (known != null) {
                return known;
            }
            final Includes read = IncludingFiles.includes(this.text, cancellation);
            this.includes = read;
            return read;
        }
    }

    /**
     * The answer of a search.
     *
     * @param roots files that can include the document: the open ones first, then the nearest first
     * @param complete whether every file was searched; {@code false} when a bound was reached or the time was spent
     * @param unread a file, folder or link that was passed over though it can lead to the document, because it is too
     *               large, may not be read or leaves the searched folders, or {@code null} when there is none; it
     *               counts when it is named like a configuration or a searched file includes it, and a file whose bytes
     *               are no text never does, because nothing can load it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    public record Found(@NotNull @Unmodifiable List<VfsPath> roots, boolean complete, @Nullable Path unread) {

        /**
         * Copies the files.
         *
         * @throws NullPointerException if {@code roots} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            roots = List.copyOf(Objects.requireNonNull(roots, "roots"));
        }
    }

    /**
     * The include lines of one file.
     *
     * @param requests the paths asked for, in normal form
     * @param cut whether the file has more of them than a load follows
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Includes(@NotNull @Unmodifiable Set<String> requests, boolean cut) {

        /**
         * The lines of a file without an include.
         */
        @NotNull
        private static final Includes NONE = new Includes(Set.of(), false);

        /**
         * Copies the paths.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Includes {
            requests = Set.copyOf(requests);
        }
    }

    /**
     * The include lines of a text that the server holds.
     *
     * @param header the text up to its last include line
     * @param includes its include lines
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Parsed(@NotNull String header, @NotNull Includes includes) {
    }

    /**
     * What is remembered of a file.
     *
     * @param time the time of its last change
     * @param size its size in bytes
     * @param identity the identity that the file system gives it, or {@code null} where it gives none
     * @param includes its include lines
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Known(@NotNull FileTime time, long size, @Nullable Object identity, @NotNull Includes includes) {

        /**
         * Reports whether the file is still the one that was read.
         *
         * @param now the attributes of the file
         * @return whether time, size and identity are the same
         */
        private boolean isCurrent(@NotNull final BasicFileAttributes now) {
            return this.size == now.size() && this.time.equals(now.lastModifiedTime())
                    && Objects.equals(this.identity, now.fileKey());
        }
    }

    /**
     * One pass over the workspace folders.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Walk implements FileVisitor<Path> {

        /**
         * What earlier searches read.
         */
        @NotNull
        private final Map<Path, Known> before;

        /**
         * The include lines by file, with the open documents from the start.
         */
        @NotNull
        private final Map<VfsPath, Includes> files;

        /**
         * The document without links, or {@code null} when it is no local file.
         */
        @Nullable
        private final Path document;

        /**
         * Token of the request.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Tells whether the time is over.
         */
        @NotNull
        private final BooleanSupplier spent;

        /**
         * What this pass read or found unchanged.
         */
        @NotNull
        private final Map<Path, Known> seen = new LinkedHashMap<>();

        /**
         * Include paths of the files in {@link #seen}.
         */
        private int requests;

        /**
         * Files with include lines passed so far.
         */
        private int searched;

        /**
         * Files and folders passed so far.
         */
        private int visited;

        /**
         * Whether the pass ended before the last file.
         */
        private boolean cut;

        /**
         * The searched folders without links.
         */
        @NotNull
        private final List<Path> folders = new ArrayList<>();

        /**
         * Links to files with include lines.
         */
        @NotNull
        private final Set<VfsPath> links = new HashSet<>();

        /**
         * The first file or folder that was passed over though a load could read it, or {@code null}.
         */
        @Nullable
        private Path unread;

        /**
         * Files and folders that were passed over and count only when a searched file includes them.
         */
        @NotNull
        private final Set<Path> passed = new LinkedHashSet<>();

        /**
         * Whether every folder was passed to its end.
         */
        private boolean whole = true;

        /**
         * Creates a pass.
         *
         * @param before what earlier searches read
         * @param files the include lines of the open documents, to which the pass adds
         * @param document the document without links, or {@code null} when it is no local file
         * @param cancellation token of the request
         * @param spent tells whether the time is over
         */
        private Walk(@NotNull final Map<Path, Known> before, @NotNull final Map<VfsPath, Includes> files,
                     @Nullable final Path document, @NotNull final Cancellation cancellation,
                     @NotNull final BooleanSupplier spent) {
            this.before = before;
            this.files = files;
            this.document = document;
            this.cancellation = cancellation;
            this.spent = spent;
        }

        /**
         * Searches one folder.
         *
         * <p>The rules for links and names of folders apply to what the folder holds and not to the folder itself,
         * because the user opened it.
         *
         * @param folder a folder of the workspace
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void search(@NotNull final Path folder) {
            this.whole = false;
            try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
                for (final Path child : children) {
                    if (this.cut) {
                        return;
                    }
                    Files.walkFileTree(child, this);
                }
            } catch (final NoSuchFileException | NotDirectoryException missing) {
                // a workspace may name a folder that is gone
            } catch (final IOException | DirectoryIteratorException unreadable) {
                this.stop(folder);
            }
            this.whole = !this.cut;
        }

        /**
         * Merges what this pass read into what is remembered.
         *
         * <p>After a whole pass nothing else is remembered. An interrupted pass keeps older files as far as the bound
         * allows, so that searches which are cancelled again and again still get ahead.
         *
         * @param remembered what is remembered now
         * @return what is remembered from now on
         */
        @NotNull
        private Map<Path, Known> remember(@NotNull final Map<Path, Known> remembered) {
            if (this.whole) {
                return this.seen;
            }
            final Map<Path, Known> merged = new HashMap<>(this.seen);
            for (final Map.Entry<Path, Known> older : remembered.entrySet()) {
                if (merged.size() >= MAX_KNOWN) {
                    break;
                }
                merged.putIfAbsent(older.getKey(), older.getValue());
            }
            return merged;
        }

        /**
         * Counts one file or folder.
         *
         * @return whether the pass goes on
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private boolean goesOn() {
            this.cancellation.checkCancelled();
            this.cut |= ++this.visited > MAX_VISITED || this.spent.getAsBoolean();
            return !this.cut;
        }

        /**
         * Enters a folder unless its name is skipped.
         *
         * @param folder the folder
         * @param attributes its attributes
         * @return how the walk goes on
         */
        @NotNull
        @Override
        public FileVisitResult preVisitDirectory(@NotNull final Path folder,
                                                 @NotNull final BasicFileAttributes attributes) {
            if (!this.goesOn()) {
                return FileVisitResult.TERMINATE;
            }
            final String name = String.valueOf(folder.getFileName());
            return SKIPPED.contains(name) || this.isOtherCheckout(folder) ? FileVisitResult.SKIP_SUBTREE
                    : FileVisitResult.CONTINUE;
        }

        /**
         * Reports whether a folder is a checkout of its own that does not hold the document.
         *
         * @param folder a folder inside a workspace folder
         * @return whether it has an entry {@code .git} and the document lies elsewhere
         */
        private boolean isOtherCheckout(@NotNull final Path folder) {
            if (!Files.exists(folder.resolve(CHECKOUT), LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            try {
                return this.document == null || !this.document.startsWith(folder.toRealPath());
            } catch (final IOException unreadable) {
                // the walk notes a folder that it cannot enter
                return false;
            }
        }

        /**
         * Reads the include lines of a file.
         *
         * @param file the file
         * @param attributes its attributes; those of the link itself for a link
         * @return how the walk goes on
         */
        @NotNull
        @Override
        public FileVisitResult visitFile(@NotNull final Path file, @NotNull final BasicFileAttributes attributes) {
            if (!this.goesOn()) {
                return FileVisitResult.TERMINATE;
            }
            final String name = folded(String.valueOf(file.getFileName()));
            if (BACKUPS.stream().anyMatch(name::endsWith)) {
                this.pass(file);
                return FileVisitResult.CONTINUE;
            }
            if (attributes.isSymbolicLink()) {
                this.link(file);
                return FileVisitResult.CONTINUE;
            }
            if (!attributes.isRegularFile() || this.seen.containsKey(file)) {
                return FileVisitResult.CONTINUE;
            }
            final VfsPath path = address(file);
            if (path != null && this.files.containsKey(path)) {
                return FileVisitResult.CONTINUE;
            }
            final Known earlier = this.before.get(file);
            final Known read = earlier != null && earlier.isCurrent(attributes) ? earlier
                    : this.read(file, attributes);
            if (read == null) {
                return FileVisitResult.CONTINUE;
            }
            if (!read.includes().requests().isEmpty()) {
                if (path == null) {
                    // a load can read the file, but the editor has no name for it
                    this.stop(file);
                    return FileVisitResult.CONTINUE;
                }
                if (this.searched == MAX_FILES) {
                    this.cut = true;
                    return FileVisitResult.TERMINATE;
                }
                this.searched++;
                this.files.put(path, read.includes());
            }
            this.keep(file, read);
            return FileVisitResult.CONTINUE;
        }

        /**
         * Reads one file.
         *
         * @param file the file
         * @param attributes its attributes
         * @return its include lines, or {@code null} when it cannot be read
         */
        @Nullable
        private Known read(@NotNull final Path file, @NotNull final BasicFileAttributes attributes) {
            if (attributes.size() > LOADER.maxBytes()) {
                // no load accepts it; one with the name of a configuration may have been meant for one all the same
                this.pass(file);
                return null;
            }
            final byte[] bytes;
            try {
                bytes = Files.readAllBytes(file);
            } catch (final NoSuchFileException gone) {
                return null;
            } catch (final IOException unreadable) {
                this.pass(file);
                return null;
            }
            Includes includes = Includes.NONE;
            if (holdsInclude(bytes) && LOADER.decode(String.valueOf(file.getFileName()), bytes)
                    instanceof final LoadResult.Loaded loaded) {
                includes = includes(loaded.text(), this.cancellation);
            }
            return new Known(attributes.lastModifiedTime(), attributes.size(), attributes.fileKey(), includes);
        }

        /**
         * Looks at a link, which is never entered.
         *
         * <p>What it names inside the searched folders is found there. A link to a file has include lines of its own,
         * because they are read from the folder of the link. A folder elsewhere cannot be searched.
         *
         * @param link the link
         */
        private void link(@NotNull final Path link) {
            if (SKIPPED.contains(String.valueOf(link.getFileName()))) {
                return;
            }
            try {
                final Path real = link.toRealPath();
                final BasicFileAttributes attributes = Files.readAttributes(real, BasicFileAttributes.class);
                if (attributes.isDirectory()) {
                    if (this.folders.stream().noneMatch(real::startsWith)) {
                        this.pass(link);
                    }
                } else if (attributes.isRegularFile()) {
                    final Known read = this.read(real, attributes);
                    final VfsPath path = address(link);
                    if (read != null && path != null && !read.includes().requests().isEmpty()
                            && this.files.putIfAbsent(path, read.includes()) == null) {
                        this.links.add(path);
                    }
                }
            } catch (final NoSuchFileException dangling) {
                // the link names nothing
            } catch (final IOException unreadable) {
                this.pass(link);
            }
        }

        /**
         * Notes a file or folder that cannot be searched and need not hold a configuration.
         *
         * @param path the file or folder
         */
        private void pass(@NotNull final Path path) {
            if (isConfigurationName(String.valueOf(path.getFileName()))) {
                this.stop(path);
            } else {
                this.passed.add(path);
            }
        }

        /**
         * Notes a file or folder that can lead to the document and cannot be searched.
         *
         * @param path the file or folder
         */
        private void stop(@NotNull final Path path) {
            if (this.unread == null) {
                this.unread = path;
            }
        }

        /**
         * Remembers one file as far as the bounds allow.
         *
         * @param file the file
         * @param read what was read of it
         */
        private void keep(@NotNull final Path file, @NotNull final Known read) {
            if (this.seen.size() < MAX_KNOWN && this.requests + read.includes().requests().size() <= MAX_REMEMBERED) {
                this.requests += read.includes().requests().size();
                this.seen.put(file, read);
            }
        }

        /**
         * Passes a file or folder that may not be read.
         *
         * @param file the file or folder
         * @param failure the reason
         * @return how the walk goes on
         */
        @NotNull
        @Override
        public FileVisitResult visitFileFailed(@NotNull final Path file, @NotNull final IOException failure) {
            if (!(failure instanceof NoSuchFileException)) {
                this.pass(file);
            }
            return this.goesOn() ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
        }

        /**
         * Leaves a folder.
         *
         * @param folder the folder
         * @param failure the reason why its listing ended early, or {@code null}
         * @return how the walk goes on
         */
        @NotNull
        @Override
        public FileVisitResult postVisitDirectory(@NotNull final Path folder, @Nullable final IOException failure) {
            if (failure != null) {
                this.pass(folder);
            }
            return FileVisitResult.CONTINUE;
        }
    }
}
